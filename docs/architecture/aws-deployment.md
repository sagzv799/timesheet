# Deployment on AWS

What runs where in AWS, and why it's shaped that way. Part of the [architecture docs](../ARCHITECTURE.md).

![AWS architecture: CloudFront, load balancer, ECS Fargate and RDS in a VPC, with Cognito, ECR, Secrets Manager, Parameter Store, CloudWatch, and the GitHub Actions release pipeline](../architecture.svg)

The diagram above is [`architecture.drawio`](../architecture.drawio), drawn with the official AWS icons.
To edit it, open it in [draw.io](https://app.diagrams.net) (or the desktop app or VS Code extension), or
import it into Lucidchart (**File → Import → draw.io**). After editing, export `architecture.svg` and
`architecture.png` again. The Mermaid diagram below shows the same setup with more detail on each part.

```mermaid
flowchart TB
    browser(["Browser"])
    cognito["Cognito user pool<br/>hosted sign-in · invite-only<br/>optional two-factor"]

    subgraph edge["Edge"]
        cf["CloudFront<br/>HTTPS · security headers<br/>caches /assets only<br/>adds a secret origin header"]
    end

    subgraph vpc["VPC · us-east-1 · two availability zones"]
        subgraph public["Public subnets"]
            alb["Application Load Balancer<br/>:80, only from CloudFront's addresses<br/>403 without the secret header"]
            task["ECS Fargate task<br/>1 × ARM, 0.5 vCPU / 1 GB<br/>Spring Boot + React<br/>rolling deploys, auto rollback"]
        end
        subgraph private["Private subnets (no internet route)"]
            rds[("RDS Postgres 17<br/>db.t4g.micro, encrypted<br/>TLS required · 7-day backups<br/>deletion protection")]
        end
    end

    subgraph regional["Regional AWS services the task uses"]
        direction LR
        ecr["ECR<br/>images, immutable tags"]
        secrets["Secrets Manager<br/>DB passwords<br/>Cognito client secret"]
        ssm["Parameter Store<br/>admin emails"]
        logs["CloudWatch Logs<br/>30 days"]
    end

    browser -- "HTTPS" --> cf
    browser -- "sign in" --> cognito
    cf -- "HTTP + secret header" --> alb
    alb -- ":8080, readiness checked" --> task
    task -- ":5432 TLS (verify-full)<br/>as timesheet_app" --> rds
    task -- "HTTPS: token exchange" --> cognito
    task -. "HTTPS: image and secrets at start,<br/>logs while running" .-> regional
```

**Each security group opens one door:** CloudFront → load balancer (80), load balancer → app (8080),
app → database (5432). The app's only other way out is HTTPS (ECR, Secrets Manager, Cognito,
CloudWatch). The database group has no way out at all.

**Why it's shaped like this**

- **CloudFront in front** gives HTTPS on its own certificate, so there's no domain or certificate to
  manage. The load balancer accepts only CloudFront's addresses *and* a secret header, because other
  CloudFront customers share those addresses.
- **No NAT gateway.** The container has a public IP so it can reach AWS services directly; its
  security group only lets the load balancer in, so the IP doesn't make it reachable. That saves about
  $32 a month.
- **One task, single-AZ database.** About 40 people logging time is a tiny load. A second task or a
  Multi-AZ standby would double the cost to survive an AWS zone failure, which a timesheet can sit out.
- **Least privilege in the database:** migrations run as the owner; the app connects as
  `timesheet_app`, which can read and write rows but can't change the schema, TRUNCATE, or UPDATE or
  DELETE the audit log.
- **No secrets in the image, the task definition, Terraform outputs or logs.** ECS injects them from
  Secrets Manager when the container starts. The app itself has no AWS permissions.
- **Cost:** about $57 a month (load balancer ~$17, public IPv4 ~$11, Fargate ~$14, RDS ~$14).
  A budget alert, set up by hand outside Terraform, watches it.

---

[← Architecture](../ARCHITECTURE.md) · Previous: [The big picture](big-picture.md) · Next: [Inside the app](inside-the-app.md)
