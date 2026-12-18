# Local Deployment & Rollback Runbook (`P2-06`)

## Automated CI/CD Pipeline (`.github/workflows/ci.yml`)
1. **Every push & PR:**
   - `build`: `./mvnw -B -DskipTests compile`
   - `lint`: `./mvnw -B checkstyle:check`
   - `test`: `./mvnw -B verify` against PostgreSQL 16 (unit, integration, ArchUnit, Flyway validation, and JaCoCo 70% line coverage gate; uploads `jacoco-report` artifact)
   - `docker`: `docker compose up -d --build --wait --wait-timeout 180`
2. **On `main` push (`deploy` job):**
   - Deploys the full six-container Docker Compose stack locally (`app`, `db`, `rabbitmq`, and the three mock billers).
   - Verifies `GET http://localhost:8080/actuator/health` returns `{"status":"UP"}`.

---

## Rollback Procedure
If a deployment on `main` fails health checks or introduces a regression:

1. **Revert on `main` (preferred for CI/CD) or check out the last known-good commit/tag:**
   ```bash
   git log --oneline -n 5
   # Option A: Revert the bad merge/commit on main and push so CD redeploys
   git revert -m 1 <bad-merge-commit>
   git push origin main

   # Option B: Immediate local rollback to a known-good tag/commit
   git checkout <last-good-tag-or-sha>
   ```
2. **Rebuild and restart the stack:**
   ```bash
   docker compose up -d --build --wait --wait-timeout 180
   ```
3. **Verify health after rollback:**
   ```bash
   curl -fsS http://localhost:8080/actuator/health
   # Expected: {"status":"UP"}
   ```
4. **Database / Flyway Note:**
   - Flyway migrations are forward-only (`ddl-auto=validate`). Never edit an already-applied migration file.
   - If the rolled-back release included a new migration, either restore the pre-deploy `pg-data` volume snapshot or add a new forward corrective migration (`V2_xx__...`).
