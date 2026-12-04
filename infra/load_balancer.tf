# Application load balancer in the public subnets. Only CloudFront can reach it (security group, plus
# a secret header from step 3.5). It checks the app's readiness endpoint and only sends traffic to
# containers that pass.

resource "aws_lb" "main" {
  name               = var.project
  load_balancer_type = "application"
  internal           = false
  subnets            = aws_subnet.public[*].id
  security_groups    = [aws_security_group.alb.id]

  # Reject requests with malformed headers instead of passing them to the app.
  drop_invalid_header_fields = true
  idle_timeout               = 60
}

resource "aws_lb_target_group" "app" {
  name        = var.project
  port        = var.app_port
  protocol    = "HTTP"
  target_type = "ip" # Fargate tasks are addressed by IP
  vpc_id      = aws_vpc.main.id

  # Readiness, not liveness: a container that's up but can't reach its database gets no traffic.
  health_check {
    path                = "/actuator/health/readiness"
    matcher             = "200"
    interval            = 15
    timeout             = 5
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }

  # In-flight requests get 30 seconds to finish when a container is replaced.
  deregistration_delay = 30
}

# Anything that didn't come through our CloudFront distribution (no secret header) gets a 403.
resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.main.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type = "fixed-response"
    fixed_response {
      content_type = "text/plain"
      message_body = "Forbidden"
      status_code  = "403"
    }
  }
}

resource "aws_lb_listener_rule" "from_cloudfront" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 1

  condition {
    http_header {
      http_header_name = local.origin_verify_header
      values           = [random_password.origin_verify.result]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.app.arn
  }
}
