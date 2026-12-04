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
  description = "owner/name of the GitHub repository (for tags)."
  type        = string
  default     = "sagzv799/timesheet"
}

variable "vpc_cidr" {
  description = "Address range of the VPC. Subnets are carved out of it."
  type        = string
  default     = "10.20.0.0/16"
}

variable "app_port" {
  description = "Port the Spring Boot container listens on."
  type        = number
  default     = 8080
}

variable "db_instance_class" {
  description = "RDS instance size. db.t4g.micro is plenty for ~40 people logging time."
  type        = string
  default     = "db.t4g.micro"
}

variable "db_deletion_protection" {
  description = "Refuse to delete the database. Turn off (and apply) before `terraform destroy`."
  type        = bool
  default     = true
}

variable "app_db_password_version" {
  description = "Bump to generate and store a new password for the app's database role, then redeploy."
  type        = number
  default     = 1
}

variable "image_tag" {
  description = "Release to run (an image tag in ECR, e.g. v0.1.0). Null until the first release: the service then runs no tasks."
  type        = string
  default     = null
}

variable "app_desired_count" {
  description = "How many app containers to run once there's an image."
  type        = number
  default     = 1
}

variable "app_cpu" {
  description = "Fargate CPU units for the app container (512 = 0.5 vCPU)."
  type        = number
  default     = 512
}

variable "app_memory" {
  description = "Fargate memory for the app container, in MiB."
  type        = number
  default     = 1024
}

variable "google_client_id" {
  description = "OAuth client ID from Google Cloud (not secret). Set in terraform.tfvars once the client exists."
  type        = string
  default     = "not-set-yet"
}
