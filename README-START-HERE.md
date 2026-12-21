# Ironbyte infrastructure setup package

Copy the contents of this package into the root of your `ironbyte-engineering-platform` repository, preserving the folder structure.

Then follow `infrastructure/README.md`.

Files included:
- `.env.infrastructure.example`
- `infrastructure/docker-compose.yml`
- `infrastructure/postgres/init/01-create-service-databases.sh`
- `infrastructure/README.md`

No existing application source files are changed by this package.

The included `.gitignore` adds `.env.infrastructure` to the ignored files. If you prefer not to replace your current `.gitignore`, add this single line to it:

```gitignore
.env.infrastructure
```
