# Sign-in for the deployed app: our own Amazon Cognito user pool.
#
#   - Self-sign-up is off. Only an admin can add someone (console, or `aws cognito-idp
#     admin-create-user`; see README). Cognito emails them a temporary password and they choose their
#     own at first sign-in. So the pool itself is the invite list: the app accepts anyone it vouches
#     for (closed-directory in SignInPolicy).
#   - Cognito hosts the sign-in page on a *.amazoncognito.com address, so there's no domain to own.
#   - The return and logout addresses are the CloudFront address, wired up here: nothing to copy by hand.
#   - Who's an admin stays a comma-separated list of emails in Parameter Store, so nobody's email is
#     in the repository.

locals {
  app_url = "https://${aws_cloudfront_distribution.main.domain_name}"
}

resource "aws_cognito_user_pool" "main" {
  name = var.project

  # Sign in with an email address, which Cognito verifies (the app requires email_verified).
  username_attributes      = ["email"]
  auto_verified_attributes = ["email"]

  admin_create_user_config {
    allow_admin_create_user_only = true

    invite_message_template {
      email_subject = "Your Timesheet account"
      email_message = "You've been added to Timesheet. Sign in at ${local.app_url} with {username} and this temporary password: {####}"
      sms_message   = "Timesheet: sign in with {username} and temporary password {####}"
    }
  }

  password_policy {
    minimum_length                   = 12
    require_lowercase                = true
    require_uppercase                = true
    require_numbers                  = true
    require_symbols                  = false
    temporary_password_validity_days = 7
  }

  # People can add an authenticator app for a second factor; it isn't forced on them.
  mfa_configuration = "OPTIONAL"
  software_token_mfa_configuration {
    enabled = true
  }

  account_recovery_setting {
    recovery_mechanism {
      name     = "verified_email"
      priority = 1
    }
  }

  # Deleting the pool deletes every account in it. Terraform must be told explicitly first.
  deletion_protection = "ACTIVE"

  # The default plan, written down: it's free up to 10,000 monthly users and allows a branded sign-in page.
  user_pool_tier = "ESSENTIALS"
}

# The hosted sign-in page: https://<prefix>.auth.<region>.amazoncognito.com
resource "aws_cognito_user_pool_domain" "main" {
  domain       = "${var.project}-${data.aws_caller_identity.current.account_id}"
  user_pool_id = aws_cognito_user_pool.main.id

  # 2 is managed login, which can be branded (below); 1 is the old hosted UI.
  managed_login_version = 2
}

resource "aws_cognito_user_pool_client" "app" {
  name         = var.project
  user_pool_id = aws_cognito_user_pool.main.id

  # Confidential client: Spring does the code exchange on the server, with PKCE as well.
  generate_secret                      = true
  allowed_oauth_flows_user_pool_client = true
  allowed_oauth_flows                  = ["code"]
  allowed_oauth_scopes                 = ["openid", "email", "profile"]
  supported_identity_providers         = ["COGNITO"]

  callback_urls = ["${local.app_url}/login/oauth2/code/cognito"]
  logout_urls   = ["${local.app_url}/?signed_out"]

  explicit_auth_flows = ["ALLOW_USER_SRP_AUTH", "ALLOW_REFRESH_TOKEN_AUTH"]

  # "User not found" and "wrong password" look the same, so the page can't be used to find out who has an account.
  prevent_user_existence_errors = "ENABLED"
  enable_token_revocation       = true
}

# The client secret Cognito generated, for ECS to hand to the app. Cognito makes it, so Terraform has to
# read it (it's in Terraform's state, in the encrypted, private state bucket). The secret version is
# write-only so that refreshing it doesn't need GetSecretValue (the read-only plan role doesn't have it).
# Its version follows the client id: a replaced client (new id, new secret) gets stored again.
resource "aws_secretsmanager_secret" "cognito_client_secret" {
  name                    = "${var.project}/cognito-client-secret"
  description             = "Secret of the Cognito app client the app signs in with"
  recovery_window_in_days = 7
}

resource "aws_secretsmanager_secret_version" "cognito_client_secret" {
  secret_id                = aws_secretsmanager_secret.cognito_client_secret.id
  secret_string_wo         = aws_cognito_user_pool_client.app.client_secret
  secret_string_wo_version = parseint(substr(sha1(aws_cognito_user_pool_client.app.id), 0, 7), 16)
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

# ---------------------------------------------------------------------------------------------------
# How the sign-in page looks. Managed login (Cognito's newer hosted pages) can be branded: the app's
# teal, its logo, a light page. settings.json is AWS's documented example with our colours swapped in
# (colours are RRGGBBAA). Managed login needs the Essentials plan, which is free up to 10,000 monthly
# users; to change the look, edit settings.json or the logo and release as usual.
# ---------------------------------------------------------------------------------------------------

resource "aws_cognito_managed_login_branding" "app" {
  user_pool_id = aws_cognito_user_pool.main.id
  client_id    = aws_cognito_user_pool_client.app.id

  # Round-tripped so formatting and key order never show up as a change.
  settings = jsonencode(jsondecode(file("${path.module}/branding/settings.json")))

  asset {
    category   = "FORM_LOGO"
    color_mode = "LIGHT"
    extension  = "SVG"
    bytes      = filebase64("${path.module}/../frontend/public/logo.svg")
  }

  asset {
    category   = "FAVICON_SVG"
    color_mode = "LIGHT"
    extension  = "SVG"
    bytes      = filebase64("${path.module}/../frontend/public/logo.svg")
  }
}
