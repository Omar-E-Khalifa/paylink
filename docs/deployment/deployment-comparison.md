# PayLink Deployment Comparison (`P2-07`)

This document compares PayLink's current **local Docker Compose** deployment against **two cloud deployment options** across cost, scaling, operational complexity, and risk.

---

## Comparison Matrix

| Dimension | Option 1: Local Docker Compose *(Current)* | Option 2: Managed PaaS (Render / Railway + Managed Postgres + CloudAMQP) | Option 3: AWS ECS Fargate + Amazon RDS + Amazon MQ |
|---|---|---|---|
| **Components** | Single host running six Compose containers: `app`, `db` (`postgres:16`), `rabbitmq` (`rabbitmq:4-management`), and 3 mock biller containers (`electroco-mock`, `aquaco-mock`, `topupnet-mock`) | PaaS web service for `app` (and mock billers for staging) + Managed PostgreSQL + CloudAMQP (RabbitMQ) | ECS Fargate tasks behind an Application Load Balancer + RDS PostgreSQL (Multi-AZ) + Amazon MQ (RabbitMQ) |
| **Estimated Monthly Cost** | **\$0** (runs on developer machine or existing university/CI host) | **~\$25â€“\$60/mo** (hobby/starter tiers for app + managed DB + small RabbitMQ plan) | **~\$140â€“\$280+/mo** (Fargate vCPU/RAM + RDS Multi-AZ + Amazon MQ + ALB + NAT/data transfer) |
| **Scaling** | Vertical only (single machine CPU/RAM); cannot scale `app` horizontally without port/host changes | Quick horizontal/vertical scaling via PaaS sliders; managed DB read replicas on higher tiers | Auto-scaling ECS tasks on CPU/RPS + RDS storage/compute scaling + Multi-AZ failover |
| **Availability & Backups** | Single point of failure (host/disk); manual volume snapshots (`pg-data`) | Managed automated daily DB backups and zero-downtime rolling deploys | High availability (Multi-AZ RDS + ECS across AZs), automated backups, point-in-time recovery |
| **Security & Compliance** | Local network only; secrets in `.env` / Compose env vars | TLS termination included; secrets in platform vault; limited VPC isolation on basic tiers | Full VPC isolation, IAM roles, KMS encryption, AWS Secrets Manager, WAF |
| **Operational Effort** | **Low** â€” 2 commands (`git clone` + `docker compose up`) | **Lowâ€“Medium** â€” Git-push deploys, managed DB/broker patching | **High** â€” Terraform/IaC, IAM, VPC/subnets, health/alarm tuning |
| **Primary Risk** | Host crash or disk loss stops all services and loses unbacked volumes | Vendor lock-in on PaaS add-ons; noisy-neighbor limits on starter tiers | Over-engineering / cost overrun for low initial traffic; slower iteration |

---

## Recommendation

1. **Course / Demo / Early Pilot (Now):** **Local Docker Compose** is the right choiceâ€”it starts the entire 6-container stack deterministically in two commands, matches the GitHub Actions local CD pipeline (`P2-06`), and costs \$0.
2. **First Production Launch (MVP):** **Managed PaaS (Option 2)** gives HTTPS, automated Postgres backups, and horizontal app scaling with minimal DevOps overhead.
3. **Regulated / High-Volume Scale:** **AWS ECS Fargate + RDS + Amazon MQ (Option 3)** becomes justified once transaction volume, PCI/regulatory isolation, and Multi-AZ SLA requirements outweigh the higher baseline cost and IaC complexity.
