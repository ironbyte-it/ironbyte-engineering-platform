# Dependabot CI Failure Audit

| Field | Value |
| :--- | :--- |
| Audit date | 2027-01-01 |
| Repository | `ironbyte-it/ironbyte-engineering-platform` |
| Base revision audited | `main` @ `59fad2c` (after PR #33) |
| Fix branch | `fix/frontend-docker-npm-version` @ `eeef8c4` (+ this report commit) |
| Scope | All 11 open Dependabot pull requests and their required GitHub Actions checks |
| Tooling constraints | No authenticated `gh` CLI/API token; Actions log download endpoint returns 403 unauthenticated. Job metadata, annotations, PR check pages and public workflow pages were used, and failures were reproduced locally. Docker daemon is unavailable locally; Docker build/scan was verified through GitHub Actions. |

---

## 1. Executive summary

At the start of the audit, **11 Dependabot PRs were open** and **5 had failing checks**:

- **#40** and **#41** failed in `Frontend CI` at the **Docker build check** step. The host CI job already pinned npm 11 (PR #33), but the frontend `Dockerfile` used `node:22-alpine`, whose bundled npm 10 rejects the npm 11 lockfile. This was a **genuine project CI/tooling defect** and has been fixed by pinning npm 11 in the Docker build stage. Both PRs were re-run and now have **all checks passing**.
- **#29**, **#30** and **#32** are older Dependabot PRs created before the Dependabot configuration and npm pin were fixed. They contain **partial Angular major upgrades** (`@angular/cli`/`@angular/build` 22.x against Angular framework/compiler 21.x) and old npm 11 lockfiles. They are **not safe to merge**; they should be **closed as obsolete** and superseded by Dependabot's grouped minor/patch updates under the updated `.github/dependabot.yml`.

The other **6 open Dependabot PRs (#34–#39)** already had all displayed checks green and require no project change.

**Fix verification:** pushing the Dockerfile fix to PR #40 and PR #41 re-ran Frontend CI and all other checks. Both PR heads now report **8 succeeded check jobs, 0 failed, 0 skipped, 0 pending** across Frontend CI, CodeQL and Security Scan, including both `Test, Build & Docker Check` and `Docker Build & Trivy Image Scan`.

---

## 2. Open Dependabot PR inventory

| PR | Update | Head SHA | Initial CI state | Classification | Action / recommendation |
| :--- | :--- | :--- | :--- | :--- | :--- |
| #41 | `@ngx-translate/http-loader` `18.0.0` → `18.2.0` | `afcfbd7` → fixed `62e477f` | **FAIL** Frontend CI run `53187729477` | npm/lockfile issue (Docker build stage npm 10 vs npm 11 lockfile) | **Fixed & re-run; all checks passing** |
| #40 | Angular group: 10 minor/patch updates (`@angular/*` 21.2.x) | `cf247da` → fixed `8669bda` | **FAIL** Frontend CI run `53187718962` | npm/lockfile issue (Docker build stage npm 10 vs npm 11 lockfile) | **Fixed & re-run; all checks passing** |
| #39 | `actions/setup-java` `4.9.1` → `6.3.0` | `caff76e` | PASS | — | Ready for normal maintainer review |
| #38 | `actions/checkout` `4.4.0` → `7.0.1` | `31457a1` | PASS | — | Ready for normal maintainer review |
| #37 | `actions/setup-node` `4.4.0` → `7.2.0` | `c29dcae` | PASS | — | Ready for normal maintainer review |
| #36 | Maven wrapper `3.3.2` → `3.4.1` in `/backend/auth-service` | `3d7892c` | PASS | — | Ready for normal maintainer review |
| #35 | `actions/upload-artifact` `4.6.2` → `7.0.2` | `e3dd612` | PASS | — | Ready for normal maintainer review |
| #34 | Maven wrapper `3.3.2` → `3.4.1` in `/backend/api-gateway` | `2780a6f` | PASS | — | Ready for normal maintainer review |
| #32 | npm_and_yarn group (4 updates, Angular build/CLI 22.x) | `a26fa87` | **FAIL** Frontend CI run `53185870238` | Dependency incompatibility (Angular 22 build requires compiler 22 while core stays 21.x) | **Do not merge; recommend close as obsolete** |
| #30 | `minimatch` update + partial `@angular/cli` 22.3.2 bump | `ef56f3d` | **FAIL** Frontend CI run `53185783789` | npm/lockfile issue (old workflow) + dependency incompatibility (partial Angular major bump) | **Do not merge; recommend close as obsolete** |
| #29 | `tar` update + partial `@angular/cli` 22.3.2 bump | `e4c4308` | **FAIL** Frontend CI run `53185782917` | npm/lockfile issue (old workflow) + dependency incompatibility (partial Angular major bump) | **Do not merge; recommend close as obsolete** |

> No pull request was merged during this audit.

---

## 3. Detailed findings

### 3.1 PR #41 and PR #40 — Docker build stage uses npm 10 against npm 11 lockfile

**Affected jobs (before fix):**

| PR | Workflow run | Failed job | Failed step | Annotation |
| :--- | :--- | :--- | :--- | :--- |
| #41 | Frontend CI #39 (`53187729477`) | `Test, Build & Docker Check` (`164705735482`) | `Docker build check` | `Process completed with exit code 1.` |
| #40 | Frontend CI #38 (`53187718962`) | `Test, Build & Docker Check` (`164705700375`) | `Docker build check` | `Process completed with exit code 1.` |

In both runs, `npm ci` with the workflow-pinned npm 11, unit tests (40 files / 77 tests), the Angular SSR build and the production dependency audit all passed. The failure was isolated to the final `docker build` step.

**Root cause:**

- `frontend/angular-app/package.json` declares `"packageManager": "npm@11.6.2"`, and the Dependabot lockfiles were generated with npm 11. They contain entries that npm 10 treats as missing from the lockfile.
- `frontend-ci.yml` pins npm 11 on the runner (merged earlier in PR #33), but `frontend/angular-app/Dockerfile` still used `FROM node:22-alpine`, which bundles npm 10, and ran `RUN npm ci --no-audit --no-fund`.
- Local reproduction with npm 10.9.9 on both PR heads:

```text
npx -y npm@10.9.9 ci --dry-run --no-audit --no-fund
# EXIT=1
npm error code EUSAGE
npm error Missing: @emnapi/core@1.11.3 from lock file
npm error Missing: @emnapi/runtime@1.11.3 from lock file
```

- Local verification with npm 11.6.2 succeeded for both PR heads:
  - `npm ci` exit 0
  - `npx ng test --watch=false`: 40 test files passed, 77 tests passed
  - `npm run build`: Angular SSR bundle generated successfully
  - `npm audit --omit=dev --audit-level=high`: 0 vulnerabilities

**Fix implemented:**

- File changed: `frontend/angular-app/Dockerfile`
- Added to the build stage before `npm ci`:

```dockerfile
# Match packageManager in package.json: node:22-alpine ships npm 10, which rejects
# lockfiles generated by npm 11 (e.g. Dependabot dependency updates).
RUN npm install -g npm@11.6.2 --no-audit --no-fund
```

- Fix branch: `fix/frontend-docker-npm-version`, commit `eeef8c4` (`fix(frontend): pin npm 11 in Docker build stage`).
- To trigger re-runs on the affected Dependabot PRs without authenticated `gh`/API access, the same one-file fix was cherry-picked onto the Dependabot branches:
  - PR #40: `8669bda` on `dependabot/npm_and_yarn/frontend/angular-app/angular-e46d08cab0`
  - PR #41: `62e477f` on `dependabot/npm_and_yarn/frontend/angular-app/ngx-translate/http-loader-18.2.0`

**Re-run verification on GitHub Actions:**

| PR | New head | Frontend CI run | Result |
| :--- | :--- | :--- | :--- |
| #40 | `8669bda` | `53189416570` (#40) | **PASS** — `Test, Build & Docker Check` (`164711074450`) and `Docker Build & Trivy Image Scan` (`164711674829`) succeeded |
| #41 | `62e477f` | `53189431327` (#41) | **PASS** — `Test, Build & Docker Check` (`164711121105`) and `Docker Build & Trivy Image Scan` (`164711710853`) succeeded |

PR checks pages for both heads report **8 succeeded jobs, 0 failed, 0 skipped, 0 pending**, including Frontend CI, CodeQL (3 jobs) and Security Scan (3 jobs). Both branch badges report `Frontend CI - passing`.

**Classification:** npm/lockfile issue (genuine project build configuration defect).
**Recommendation:** Merge the Dockerfile fix into `main` first; then merge #40/#41 after normal maintainer review (or let Dependabot rebase them once the fix is on `main`).

---

### 3.2 PR #32 — Angular 22 build/CLI incompatible with Angular 21 compiler/core

**Failed job:** Frontend CI run `53185870238`, job `Test, Build & Docker Check` (`164699864406`), step `Install dependencies` — exit code 1.

**Root cause:**

- PR #32 bumps `@angular/build` and `@angular/cli` to `^22.3.2`, while `@angular/compiler`, `@angular/compiler-cli`, `@angular/core` and the other framework packages remain on 21.2.x.
- Local reproduction with npm 11.6.2:

```text
npm ci --no-audit --no-fund
# EXIT=1
npm error code ERESOLVE
npm error While resolving: @angular/build@22.3.2
npm error Found: @angular/compiler@21.2.25
npm error Could not resolve dependency:
npm error Conflicting peer dependency: @angular/compiler@22.3.4
```

- Under the old workflow, CI also hit the npm 10/npm 11 lockfile mismatch first; even with npm 11 the peer dependency conflict remains.
- This is a partial major upgrade from before Dependabot's Angular major-update ignore rule was added in PR #33.

**Classification:** dependency incompatibility.
**Fix / recommendation:** **Do not merge.** Close as obsolete once #40 or a new grouped minor/patch update is available. A future Angular 22 upgrade must be done as one coordinated change (all `@angular/*` framework/build/CLI/compiler packages, TypeScript compatibility, Node runtime and Docker base image minimum versions) and verified with the full test/build/scan suite.

---

### 3.3 PR #29 and PR #30 — Old lockfile/npm mismatch plus partial Angular CLI 22 bump

**Failed jobs:**

| PR | Workflow run | Failed job | Failed step | Annotation |
| :--- | :--- | :--- | :--- | :--- |
| #29 | Frontend CI run `53185782917` | `Test, Build & Docker Check` (`164699583190`) | `Install dependencies` | `Process completed with exit code 1.` |
| #30 | Frontend CI run `53185783789` | `Test, Build & Docker Check` (`164699585567`) | `Install dependencies` | `Process completed with exit code 1.` |

**Root cause:**

1. These runs predate PR #33's npm 11 pin on the GitHub runner. Reproduced locally with npm 10.9.9 on both PR heads:

```text
npx -y npm@10.9.9 ci --dry-run --no-audit --no-fund
# EXIT=1
npm error code EUSAGE
npm error Missing: @emnapi/core@1.11.3 from lock file
npm error Missing: @emnapi/runtime@1.11.3 from lock file
npm error Missing: chokidar@6.0.1 from lock file
```

2. Both PRs modify `package.json` to bump only `@angular/cli` from `^21.2.27` to `^22.3.2`, while `@angular/build`, `@angular/compiler-cli`, `@angular/core` and the other Angular packages stay on 21.2.x. This is an unsupported partial Angular major upgrade, not a clean security-only lockfile update.
3. Local npm 11.6.2 `npm ci` succeeds, but `npx ng version` exits 3 on the local Node `v24.13.0` because Angular CLI 22 requires Node `v22.22.3`, `v24.15.0` or `v26.0.0`. Regardless of runner Node version, mixing CLI 22 with build/framework 21 is not a supported combination and should not be merged.
4. PR #33 added Dependabot major-version ignore rules for `@angular/*`, `@angular-devkit/*` and `typescript`, plus a grouped minor/patch Angular update, which is the correct mechanism for these updates. PR #40 is the resulting valid grouped Angular 21.2.x update.

**Classification:** npm/lockfile issue (old CI failure) + dependency incompatibility (partial Angular major bump).
**Fix / recommendation:** **No code fix is appropriate.** Recommend closing #29 and #30 as obsolete/superseded. The workflow pin and Dependabot rules already merged in #33 prevent recurrence.

---

## 4. Passing Dependabot PRs (no changes needed)

All displayed checks on these PRs were green at audit time (0 failed, 0 pending, 0 skipped):

| PR | Checks observed |
| :--- | :--- |
| #34 | 9 jobs succeeded (Backend/API Gateway, CodeQL, Security Scan, Docker/Trivy) |
| #35 | 14 jobs succeeded |
| #36 | 9 jobs succeeded |
| #37 | 8 jobs succeeded |
| #38 | 14 jobs succeeded |
| #39 | 12 jobs succeeded |

These PRs are candidates for normal maintainer review and merge; none were merged automatically.

---

## 5. Verification summary

| Check | Evidence | Result |
| :--- | :--- | :--- |
| npm 10 lockfile failure reproduced | `npx -y npm@10.9.9 ci --dry-run` on PR #29, #30, #40, #41 worktrees | Exit 1 / `EUSAGE` missing `@emnapi/core@1.11.3`, `@emnapi/runtime@1.11.3` (plus `chokidar@6.0.1` for #29/#30) |
| PR #40/#41 host build/test proof | Local npm 11.6.2: `npm ci`, `ng test`, `npm run build`, `npm audit --omit=dev --audit-level=high` | Exit 0; 40 files / 77 tests passed; production audit 0 vulnerabilities |
| PR #32 peer conflict proof | Local npm 11.6.2 `npm ci` | Exit 1 / `ERESOLVE`: `@angular/build@22.3.2` requires `@angular/compiler@^22.0.0`, found 21.2.25 |
| Dockerfile fix on GitHub Actions | New runs `53189416570` (PR #40) and `53189431327` (PR #41) | Both `Test, Build & Docker Check` and `Docker Build & Trivy Image Scan` succeeded |
| Full check suites on fixed PRs | PR #40 and #41 checks pages | 8 succeeded, 0 failed, 0 skipped, 0 pending each; Frontend CI badges passing |
| Existing passing PRs untouched | PR #34–#39 checks pages | All green (see table above) |
| Dependabot recurrence prevention | `.github/dependabot.yml` (merged in #33) + PR #40 grouped minor/patch update | Major Angular/TypeScript updates ignored; PR #40 is a valid 21.2.x grouped update and passes after Dockerfile fix |

### Known audit limitations

- GitHub Actions raw logs require authentication (403 unauthenticated), so exact failure text was reproduced locally rather than downloaded from the job log endpoint. Step names, annotations and conclusions were read from public GitHub job/run pages.
- No `gh` CLI or authenticated API token was available, so PRs could not be closed or merged, and no separate PR could be opened through the API. The fix and this report were pushed to `fix/frontend-docker-npm-version`; Dependabot branches #40/#41 were updated by cherry-pick to trigger the verified re-runs.
- Docker daemon is unavailable locally; Docker task execution was verified by the GitHub Actions Linux runners (both Docker build check and image build + Trivy scan passed).

---

## 6. Recommended next actions

1. Open/merge a PR for branch `fix/frontend-docker-npm-version` (contains commit `eeef8c4` fixing the frontend Dockerfile plus this audit report).
2. After the Dockerfile fix is on `main`, merge #40 and #41 after normal review (they are green; they currently also carry the cherry-picked Dockerfile fix commit, or can be rebased by Dependabot once `main` contains the fix).
3. Close #29, #30 and #32 as obsolete/superseded; do not merge partial Angular 22 upgrades.
4. Review and merge #34–#39 through the normal approval process; all checks are green.
5. Schedule any future Angular 22 migration as a separate coordinated change covering Angular framework/build/CLI/compiler, TypeScript, Node runtime and Docker base images.
