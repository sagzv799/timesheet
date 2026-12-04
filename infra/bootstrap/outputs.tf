output "region" {
  value = var.region
}

output "state_bucket" {
  description = "Put this in infra/backend.hcl (bucket = ...)."
  value       = aws_s3_bucket.state.bucket
}

output "plan_role_arn" {
  description = "GitHub repository variable AWS_PLAN_ROLE_ARN."
  value       = aws_iam_role.plan.arn
}

output "deploy_role_arn" {
  description = "GitHub variable AWS_DEPLOY_ROLE_ARN (on the production environment)."
  value       = aws_iam_role.deploy.arn
}
