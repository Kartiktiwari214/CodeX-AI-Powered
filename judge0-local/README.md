# Local Judge0 Community Edition Setup (`judge0-local`)

This directory contains the local **Judge0 Community Edition v1.13.1** Docker Compose setup used by **CodeX With kartik** for isolated multi-language compilation and execution.

## Prerequisites

1. **Docker** and **Docker Compose v2** (`docker compose`).
2. **Linux / WSL2 cgroup v1 note**:
   - Judge0 CE v1.13.1 sandboxing (`isolate`) relies on **cgroup v1**.
   - On Linux hosts using cgroup v2 (such as Ubuntu 22.04+), ensure `systemd.unified_cgroup_hierarchy=0` is added to `GRUB_CMDLINE_LINUX` in `/etc/default/grub`, run `sudo update-grub`, and reboot.
   - On Windows, install **Docker Desktop** with WSL2 backend and ensure cgroup v1 compatibility if using `judge0/judge0:1.13.1`.

## Configuration

1. Copy the template config file:
   ```powershell
   Copy-Item judge0.conf.example judge0.conf
   ```
2. Edit `judge0.conf` and replace the placeholder values for `POSTGRES_PASSWORD` and `REDIS_PASSWORD` with strong random values.

## Starting Judge0

Start the database and Redis first, wait for initialization, then launch the Judge0 server and worker containers:

```powershell
cd judge0-local
docker compose up -d db redis
Start-Sleep -Seconds 10
docker compose up -d
Start-Sleep -Seconds 5
```

## Verifying Judge0

- Open Swagger UI: `http://localhost:2358/docs`
- Check languages endpoint: `http://localhost:2358/languages`

## Stopping Judge0

```powershell
cd judge0-local
docker compose down
```

To also remove the persistent PostgreSQL volume:

```powershell
docker compose down -v
```
