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

variable "github_owner_id" {
  description = "Numeric id of the repository's owner (gh api repos/OWNER/REPO --jq .owner.id)."
  type        = number
  default     = 22218090
}

variable "github_repo_id" {
  description = "Numeric id of the repository (gh api repos/OWNER/REPO --jq .id)."
  type        = number
  default     = 1501338310
}

variable "deploy_environment" {
  description = "GitHub environment whose workflow runs may use the deploy role."
  type        = string
  default     = "production"
}
