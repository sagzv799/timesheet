# One-time setup, run by a person with admin rights, before anything else.
# Its own state stays local (terraform.tfstate here, gitignored): this is what creates the bucket
# every other stack keeps its state in. See README.md for how to run it and how to move its state.

terraform {
  required_version = ">= 1.10"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.75"
    }
  }
}

provider "aws" {
  region = var.region

  default_tags {
    tags = {
      Project   = var.project
      Stack     = "bootstrap"
      ManagedBy = "terraform"
      Repo      = var.github_repo
    }
  }
}

data "aws_caller_identity" "current" {}
data "aws_partition" "current" {}
