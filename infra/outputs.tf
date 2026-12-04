output "vpc_id" {
  value = aws_vpc.main.id
}

output "public_subnet_ids" {
  value = aws_subnet.public[*].id
}

output "private_subnet_ids" {
  value = aws_subnet.private[*].id
}

output "db_endpoint" {
  value = aws_db_instance.main.address
}

output "db_owner_secret_arn" {
  description = "Secrets Manager secret RDS manages for the owner user (JSON: username, password)."
  value       = aws_db_instance.main.master_user_secret[0].secret_arn
}

output "app_db_secret_arn" {
  value = aws_secretsmanager_secret.app_db.arn
}

output "ecr_repository_url" {
  description = "Push release images here."
  value       = aws_ecr_repository.app.repository_url
}

output "alb_dns_name" {
  description = "The load balancer's own address. Only CloudFront can reach it."
  value       = aws_lb.main.dns_name
}

output "ecs_cluster" {
  value = aws_ecs_cluster.main.name
}

output "ecs_service" {
  value = aws_ecs_service.app.name
}

output "app_url" {
  description = "Where people use the app."
  value       = "https://${aws_cloudfront_distribution.main.domain_name}"
}

output "cognito_user_pool_id" {
  description = "Add people with: aws cognito-idp admin-create-user --user-pool-id <this> --username <email>"
  value       = aws_cognito_user_pool.main.id
}

output "sign_in_page" {
  value = "https://${aws_cognito_user_pool_domain.main.domain}.auth.${var.region}.amazoncognito.com"
}

output "live_image_tag" {
  description = "The release the service is set to run (none before the first release)."
  value       = coalesce(var.image_tag, "none")
}
