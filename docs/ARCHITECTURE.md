# Architecture

How the timesheet app is put together: who uses it, what runs where, what's inside the app, what it
stores, and how a change gets to production. For the API itself see [API.md](API.md); for the reasoning
behind each choice, [DECISIONS.md](DECISIONS.md).

![AWS architecture: CloudFront, load balancer, ECS Fargate and RDS in a VPC, with Cognito, ECR, Secrets Manager, Parameter Store, CloudWatch, and the GitHub Actions release pipeline](architecture.svg)

**In one sentence:** a single Spring Boot service that serves both the React app and its JSON API from
one origin, with Postgres for everything it keeps, sign-in delegated to an OpenID Connect provider,
running as one container on AWS behind CloudFront, and released by pushing a git tag.

## The diagrams

Each one has its own page, with notes on why it's shaped that way:

| Page | What it shows |
|---|---|
| [The big picture](architecture/big-picture.md) | Who uses the app, its three parts, and what it talks to |
| [Deployment on AWS](architecture/aws-deployment.md) | What runs where in AWS, network rules, secrets and cost. Includes the draw.io diagram above and how to edit it |
| [Inside the app](architecture/inside-the-app.md) | The layers of the React app and the Spring Boot backend |
| [The data model](architecture/data-model.md) | Every database table, its keys, and how the tables link |
| [From commit to production](architecture/release-pipeline.md) | How a change is tested, released and rolled back |
| [Running it locally](architecture/local-setup.md) | The full Docker setup, and the one for day-to-day development |

The API's main flows (signing in, logging time, submitting a week and so on) are drawn as sequence
diagrams in [API.md](API.md).

## What's deliberately not here

- **A second app instance or Multi-AZ database**: high availability for ~40 users costs more than a
  rare outage of a timesheet does.
- **A NAT gateway, private VPC endpoints, WAF, flow logs**: each costs money every month for little
  benefit at this size; noted in DECISIONS.md with what would change the call.
- **A message queue, cache or separate frontend hosting**: nothing in the workload needs them, and
  each would be another moving part to run.
- **Monitoring beyond logs and a budget alert**: error-rate and uptime alarms are the first thing
  I'd add.
