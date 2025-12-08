# Proof-of-Concept Environment

## Docker Compose (Postgres + Kafka)

```bash
docker compose -f proof-of-concept/docker-compose.yml up -d
# Postgres: jdbc:postgresql://localhost:5432/catnib_poc (user: catnib, password: secret)
# Kafka: PLAINTEXT://localhost:9092
```

Bring the stack down when finished:

```bash
docker compose -f proof-of-concept/docker-compose.yml down
```
