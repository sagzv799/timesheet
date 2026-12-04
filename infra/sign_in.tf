# Google sign-in for the deployed app. No Workspace domain, so who may sign in is an explicit invite
# list (see SignInPolicy). Values that are personal or secret are never in this repository or in
# Terraform state:
#
#   Google client secret  Secrets Manager. Terraform creates the empty secret; a person puts the value
#                         in once (infra/README.md).
#   invite list, admins   Parameter Store, comma-separated emails. Terraform creates them with a
#                         placeholder and then leaves the value alone; a person edits them.
#
# ECS reads all three when a task starts; changing them takes a restart, not a deploy.

resource "aws_secretsmanager_secret" "google_client_secret" {
  name                    = "${var.project}/google-client-secret"
  description             = "Client secret of the Google OAuth client the app signs in with"
  recovery_window_in_days = 7
}

resource "aws_ssm_parameter" "allowed_emails" {
  name        = "/${var.project}/allowed-emails"
  description = "Invite list: comma-separated emails that may sign in"
  type        = "String"
  value       = "nobody@example.invalid"

  lifecycle {
    ignore_changes = [value]
  }
}

resource "aws_ssm_parameter" "admin_emails" {
  name        = "/${var.project}/admin-emails"
  description = "Comma-separated emails that become admins when they sign in"
  type        = "String"
  value       = "nobody@example.invalid"

  lifecycle {
    ignore_changes = [value]
  }
}
