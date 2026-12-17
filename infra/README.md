# Infrastructure

Everything the deployed app runs on, in AWS (`us-east-1`):

```
browser ─HTTPS─▶ CloudFront ─HTTP + secret header─▶ load balancer ─▶ ECS Fargate (1 ARM task) ─TLS─▶ RDS Postgres
                                                                         │
                                       Secrets Manager / Parameter Store ┘ (read by ECS at task start)
```

- [`bootstrap/`](bootstrap/README.md): run once by a person. State bucket and the GitHub Actions roles.
- This folder: the network, database, app, load balancer and CloudFront. State in the bucket.

```bash
cd infra
terraform init -backend-config=backend.hcl -backend-config="bucket=timesheet-tfstate-<account id>"
terraform plan
```

Releases apply it from GitHub Actions with the new image tag (`-var image_tag=v1.2.3`). The workflows
read the AWS account from the `AWS_ACCOUNT_ID` repository variable and skip every AWS step without it.

**Applying by hand after the first release:** always pass the live version, or Terraform will scale
the app down to zero (no image tag means "nothing released yet"):

```bash
terraform apply -var "image_tag=$(terraform output -raw live_image_tag)"
```

## Adding people

Sign-in is an Amazon Cognito user pool that only admins can add people to. There's no Google Cloud
or other outside account involved.

```bash
POOL=$(terraform -chdir=infra output -raw cognito_user_pool_id)
aws cognito-idp admin-create-user --user-pool-id "$POOL" --username alice@example.com \
  --user-attributes Name=email,Value=alice@example.com Name=email_verified,Value=true Name=name,Value="Alice Martin"
```

Cognito emails them a temporary password (valid 7 days); they choose their own at first sign-in, and
can add an authenticator app as a second factor. Removing someone: `admin-disable-user` (keeps their
history) or `admin-delete-user`.

**Admins** are a comma-separated list of emails in Parameter Store. Terraform created it with a
placeholder and leaves the value alone after that:

```bash
aws ssm put-parameter --name /timesheet/admin-emails --overwrite --value 'you@example.com'
```

It takes effect when the app next starts (a release, or *Update service → Force new deployment* in
the ECS console), and promotes only: taking someone off doesn't demote them.

## Cost

About $57 a month while running: load balancer ~$17, public IPv4 addresses ~$11, one Fargate task
~$14, RDS ~$14, secrets and parameters ~$1, CloudFront pennies at this traffic, Cognito free (under 10,000
monthly users).

## Tearing it all down

```bash
terraform apply -var db_deletion_protection=false   # lift the database's deletion protection
terraform destroy                                    # takes a final database snapshot first
```

Then `bootstrap/` (see its README).
