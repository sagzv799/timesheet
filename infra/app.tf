# The app: one Fargate task (ARM/Graviton) running the release image, behind the load balancer.
#
# Deploys are rolling: ECS starts the new task, waits until the load balancer sees it healthy, then
# stops the old one. A release that never gets healthy is rolled back to the previous one
# automatically (the deployment circuit breaker), and Terraform waits to see which happened.

locals {
  running       = var.image_tag != null
  image         = "${aws_ecr_repository.app.repository_url}:${coalesce(var.image_tag, "none")}"
  db_owner_arn  = aws_db_instance.main.master_user_secret[0].secret_arn
  container     = "app"
  ecs_task_arns = "arn:${data.aws_partition.current.partition}:ecs:${var.region}:${data.aws_caller_identity.current.account_id}"
}

resource "aws_ecs_cluster" "main" {
  name = var.project

  # Container Insights costs extra; the app's own logs and the load balancer's metrics are enough here.
  setting {
    name  = "containerInsights"
    value = "disabled"
  }
}

# ---- roles ----------------------------------------------------------------------------------------

data "aws_iam_policy_document" "ecs_tasks_trust" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }
    condition {
      test     = "ArnLike"
      variable = "aws:SourceArn"
      values   = ["${local.ecs_task_arns}:*"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [data.aws_caller_identity.current.account_id]
    }
  }
}

# Used by ECS itself to start the task: pull the image, write logs, fetch the secrets.
# The app code never gets these permissions (there's no task role: the app calls no AWS APIs).
resource "aws_iam_role" "ecs_execution" {
  name               = "${var.project}-ecs-execution"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_trust.json
}

resource "aws_iam_role_policy_attachment" "ecs_execution_basics" {
  role       = aws_iam_role.ecs_execution.name
  policy_arn = "arn:${data.aws_partition.current.partition}:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy"
}

data "aws_iam_policy_document" "ecs_execution_secrets" {
  statement {
    sid     = "ReadOnlyTheAppsSecrets"
    actions = ["secretsmanager:GetSecretValue"]
    resources = [
      local.db_owner_arn,
      aws_secretsmanager_secret.app_db.arn,
      aws_secretsmanager_secret.cognito_client_secret.arn,
    ]
  }

  statement {
    sid       = "ReadOnlyTheAppsParameters"
    actions   = ["ssm:GetParameters"]
    resources = [aws_ssm_parameter.admin_emails.arn]
  }
}

resource "aws_iam_role_policy" "ecs_execution_secrets" {
  name   = "${var.project}-read-app-secrets"
  role   = aws_iam_role.ecs_execution.id
  policy = data.aws_iam_policy_document.ecs_execution_secrets.json
}

# ---- task definition ------------------------------------------------------------------------------

resource "aws_ecs_task_definition" "app" {
  family                   = var.project
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = var.app_cpu
  memory                   = var.app_memory
  execution_role_arn       = aws_iam_role.ecs_execution.arn

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = "ARM64"
  }

  container_definitions = jsonencode([
    {
      name      = local.container
      image     = local.image
      essential = true

      portMappings = [{ containerPort = var.app_port, protocol = "tcp" }]

      environment = [
        { name = "SPRING_PROFILES_ACTIVE", value = "aws" },
        { name = "APP_VERSION", value = coalesce(var.image_tag, "none") },
        { name = "PUBLIC_URL", value = "https://${aws_cloudfront_distribution.main.domain_name}" },
        { name = "COGNITO_DOMAIN", value = "https://${aws_cognito_user_pool_domain.main.domain}.auth.${var.region}.amazoncognito.com" },
        { name = "COGNITO_ISSUER", value = "https://${aws_cognito_user_pool.main.endpoint}" },
        { name = "COGNITO_CLIENT_ID", value = aws_cognito_user_pool_client.app.id },
        { name = "DB_HOST", value = aws_db_instance.main.address },
        { name = "DB_PORT", value = tostring(aws_db_instance.main.port) },
        { name = "DB_NAME", value = aws_db_instance.main.db_name },
      ]

      # Fetched by ECS at task start and handed to the container as environment variables; never in
      # the task definition, Terraform state or logs.
      secrets = [
        { name = "DB_OWNER_USERNAME", valueFrom = "${local.db_owner_arn}:username::" },
        { name = "DB_OWNER_PASSWORD", valueFrom = "${local.db_owner_arn}:password::" },
        { name = "APP_DB_PASSWORD", valueFrom = aws_secretsmanager_secret.app_db.arn },
        { name = "COGNITO_CLIENT_SECRET", valueFrom = aws_secretsmanager_secret.cognito_client_secret.arn },
        { name = "ADMIN_EMAILS", valueFrom = aws_ssm_parameter.admin_emails.arn },
      ]

      logConfiguration = {
        logDriver = "awslogs"
        options = {
          awslogs-group         = aws_cloudwatch_log_group.app.name
          awslogs-region        = var.region
          awslogs-stream-prefix = "app"
        }
      }
    }
  ])
}

# ---- service --------------------------------------------------------------------------------------

resource "aws_ecs_service" "app" {
  name            = var.project
  cluster         = aws_ecs_cluster.main.id
  task_definition = aws_ecs_task_definition.app.arn
  desired_count   = local.running ? var.app_desired_count : 0
  launch_type     = "FARGATE"

  network_configuration {
    subnets          = aws_subnet.public[*].id
    security_groups  = [aws_security_group.app.id]
    assign_public_ip = true # outbound to AWS APIs and Cognito without a NAT gateway; nothing can get in
  }

  load_balancer {
    target_group_arn = aws_lb_target_group.app.arn
    container_name   = local.container
    container_port   = var.app_port
  }

  # Start the new task before stopping the old one, so a deploy has no downtime.
  deployment_minimum_healthy_percent = 100
  deployment_maximum_percent         = 200

  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  # Spring Boot plus migrations take a little while; don't judge health before then.
  health_check_grace_period_seconds = 120

  propagate_tags = "SERVICE"

  # The release pipeline's `terraform apply` returns only once the new version is serving (or has
  # been rolled back), so a failed release fails the pipeline.
  wait_for_steady_state = local.running

  depends_on = [aws_lb_listener_rule.from_cloudfront, aws_secretsmanager_secret_version.cognito_client_secret]
}
