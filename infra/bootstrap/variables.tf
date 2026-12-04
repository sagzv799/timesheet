variable "region" {
  description = "AWS region for everything."
  type        = string
  default     = "us-east-1"
}

variable "project" {
  description = "Short name used in resource names and tags."
  type        = string
  default     = "timesheet"
}

variable "github_repo" {
  description = "owner/name of the GitHub repository allowed to use the roles."
  type        = string
  default     = "sagzv799/timesheet"
}

variable "deploy_environment" {
  description = "GitHub environment whose workflow runs may use the deploy role."
  type        = string
  default     = "production"
}
