# From commit to production

How a change is tested, released and rolled back. Part of the [architecture docs](../ARCHITECTURE.md).

```mermaid
flowchart LR
    dev(["Developer"])
    pr["Pull request"]

    subgraph gha["GitHub Actions"]
        ci["CI<br/>backend tests (Testcontainers)<br/>frontend lint · types · tests<br/>ARM image build<br/>Terraform fmt · validate · plan"]
        release["Release (on a v* tag)<br/>CI again on the tagged commit<br/>build + push image<br/>terraform apply -var image_tag<br/>smoke test"]
    end

    subgraph aws["AWS"]
        roles["IAM roles via GitHub OIDC<br/>plan: read-only<br/>deploy: production environment only"]
        state[("S3<br/>Terraform state<br/>versioned, encrypted")]
        ecr2["ECR"]
        ecs2["ECS rolling deploy<br/>new task healthy → old one stops<br/>never healthy → rolled back"]
        live["Live site<br/>/actuator/info reports the version"]
    end

    dev --> pr --> ci
    dev -- "git tag v1.2.3 && git push" --> release
    ci & release -- "short-lived token" --> roles
    release --> ecr2
    release -- "plan / apply" --> state
    release --> ecs2 --> live
    release -. "fails unless the new<br/>version is live and UP" .-> live
```

- **No stored AWS keys.** GitHub signs in to AWS with a short-lived token; the roles trust only this
  repository (by its immutable ids). Pull requests get a read-only role that can only plan.
- **The image tag is the only thing that changes between releases**, and it's an ordinary Terraform
  variable, so the app and the infrastructure deploy the same way.
- **Rolling back** is re-running an older tag's release: its image is still in ECR.

---

[← Architecture](../ARCHITECTURE.md) · Previous: [The data model](data-model.md) · Next: [Running it locally](local-setup.md)
