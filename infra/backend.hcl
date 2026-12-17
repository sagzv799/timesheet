# The bucket (timesheet-tfstate-<account id>, created by infra/bootstrap) is passed at init time.
key          = "main/terraform.tfstate"
region       = "us-east-1"
encrypt      = true
use_lockfile = true
