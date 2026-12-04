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
terraform init -backend-config=backend.hcl
terraform plan
```

Releases apply it from GitHub Actions with the new image tag (`-var image_tag=v1.2.3`).

**Applying by hand after the first release:** always pass the live version, or Terraform will scale
the app down to zero (no image tag means "nothing released yet"):

```bash
terraform apply -var "image_tag=$(terraform output -raw live_image_tag)"
```

## One-time setup a person has to do

These hold personal or secret values, so they're never in the repository or in Terraform state.

### 1. Google sign-in client

1. In [Google Cloud console](https://console.cloud.google.com/) → APIs & Services → **OAuth consent
   screen**: user type *External*, app name *Timesheet*. Leave it in **Testing** and add the people
   who should sign in as test users (Google itself then refuses anyone else, a second gate on top of
   the app's invite list).
2. → **Credentials** → Create credentials → **OAuth client ID** → *Web application*. Authorised
   redirect URI: the `google_redirect_uri` output (`terraform output google_redirect_uri`).
3. Put the **client ID** (not secret) in `infra/terraform.tfvars`:
   ```hcl
   google_client_id = "1234-abc.apps.googleusercontent.com"
   ```
4. Put the **client secret** into Secrets Manager yourself (it never goes through chat, the repo or
   Terraform):
   ```bash
   aws secretsmanager put-secret-value --secret-id timesheet/google-client-secret --secret-string '<client secret>'
   ```

### 2. Who may sign in, and who's an admin

Comma-separated emails, in Parameter Store. Terraform created them with a placeholder and leaves the
value alone after that:

```bash
aws ssm put-parameter --name /timesheet/allowed-emails --overwrite --value 'you@gmail.com,reviewer@example.com'
aws ssm put-parameter --name /timesheet/admin-emails   --overwrite --value 'you@gmail.com'
```

Changes take effect when the app next starts (a release, or *Update service → Force new deployment*
in the ECS console).

## Cost

About $57 a month while running: load balancer ~$17, public IPv4 addresses ~$11, one Fargate task
~$14, RDS ~$14, secrets and parameters ~$1, CloudFront pennies at this traffic.

## Tearing it all down

```bash
terraform apply -var db_deletion_protection=false   # lift the database's deletion protection
terraform destroy                                    # takes a final database snapshot first
```

Then `bootstrap/` (see its README).
