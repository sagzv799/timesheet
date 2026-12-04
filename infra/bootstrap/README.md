# Bootstrap (run once)

Creates what every other part of the deployment needs, and that nothing else can create for itself:

- an S3 bucket for Terraform state (versioned, encrypted, private, HTTPS only);
- GitHub's login provider in IAM, so GitHub Actions can get into AWS without stored keys;
- two roles for GitHub Actions: **plan** (read-only; pull requests and `main`) and **deploy**
  (changes things; only workflow runs in the `production` GitHub environment).

Run it as a person with admin rights in the account:

```bash
cd infra/bootstrap
terraform init
terraform plan
terraform apply
```

It prints the bucket name and the two role ARNs. Then, in the GitHub repository settings:

1. **Variables** (Settings → Secrets and variables → Actions → Variables): `AWS_REGION` and
   `AWS_PLAN_ROLE_ARN`.
2. **Environment** `production` (Settings → Environments): add variable `AWS_DEPLOY_ROLE_ARN`, and
   under deployment branches and tags allow only tags matching `v*`. Optionally add yourself as a
   required reviewer.

None of these values are secrets; a role can only be used by this repository's workflows.

## Its own state

This stack's state stays in `terraform.tfstate` in this folder (gitignored), because it's the stack
that creates the state bucket. Keep that file somewhere safe, or move it into the bucket once it
exists:

```bash
terraform init -migrate-state \
  -backend-config="bucket=<state_bucket output>" \
  -backend-config="key=bootstrap/terraform.tfstate" \
  -backend-config="region=us-east-1" -backend-config="use_lockfile=true"
```

(after adding an empty `backend "s3" {}` block to `versions.tf`).

## Tearing down

The state bucket has `prevent_destroy`, so `terraform destroy` here refuses until you remove that
line. Destroy the main stack (`infra/`) first.
