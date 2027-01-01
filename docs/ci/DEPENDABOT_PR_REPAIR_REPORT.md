# Dependabot PR Repair Report

| Field | Value |
| :--- | :--- |
| Date | 2027-01-01 |
| Repository | `ironbyte-it/ironbyte-engineering-platform` |
| Baseline | `main` @ `c866b25` (PR #42 merged; frontend dependency files unchanged from `a13c417`) |
| Scope | Repair open Dependabot PRs #29 (`tar`), #30 (`minimatch`) and #32 (`css-what`, `domutils`, `glob`, `vite`) |
| Report branch | `docs/dependabot-pr-repair-report` (branched from `origin/main` @ `c866b25`) |
| Local tooling | Node `v24.13.0`, npm `11.6.2`, Windows; Docker CLI installed but local daemon unavailable |
| Constraint | No direct changes to `main`; no PR merged; no `--force`/`--legacy-peer-deps`; no audits/scans disabled; no tests removed |

## 1. Executive summary

All three Dependabot pull requests were inspected, repaired on their own Dependabot branches, validated locally, pushed, and verified through the latest GitHub Actions runs on the pushed commits.

- **Original #29/#30 problem:** both branches had the **same tree** despite different titles (`tar` vs `minimatch`). They bumped only `@angular/cli` from `^21.2.27` to `^22.3.2`, leaving the Angular build/framework packages on 21.2.x. The Angular CLI 22 tree dropped `tar`, `minimatch` and `glob` indirectly instead of updating them, introduced an unsupported Angular major mix, and failed CI.
- **Original #32 problem:** `@angular/build` and `@angular/cli` were bumped to `^22.3.2` against Angular framework/compiler 21.2.x and TypeScript `~5.9.2`. `@angular/build@22.3.2` requires Angular 22 peers and TypeScript `>=6.0 <6.1`, so clean install with npm 11 fails with `ERESOLVE`. It also proposed Vite `8.3.8`, which is an Angular 22 toolchain dependency, not an Angular 21-compatible update.
- **Repair strategy:** keep Angular on the existing compatible 21.x line and apply focused dependency overrides/lockfile refreshes:
  - **#29:** pin `tar` to `8.2.4` via `overrides`; lockfile regenerated; `tar` audit finding cleared.
  - **#30:** pin `minimatch` to `11.0.33` via `overrides`; lockfile regenerated; `minimatch` audit finding cleared.
  - **#32:** keep Angular 21; align the HTML/CSS optimizer dependency stack with `beasties@0.5.7` (bringing `css-what@8.1.0`, `domutils@4.2.0`, `css-select@7.0.0`, `htmlparser2@12.0.0`, etc.), pin `glob@15.0.21` and `vite@7.3.8`; lockfile regenerated. This clears the critical Vite finding, the `css-what`/`domutils` findings, and the `glob` finding while keeping Angular 21 compatibility.
- **Verification:** each repaired branch passed local clean install, 40 test files / 77 tests, production/SSR build, production audit (0 vulnerabilities), and full audit capture. On GitHub Actions, **all 10 checks passed for each final head** across Frontend CI (including module tests, SSR build, production audit, Docker build, SBOM generation and Trivy image scan), CodeQL and Security Scan.
- **No PRs merged.** All three are ready for human review subject to the documented override caveats in Section 8.

| PR | Branch | Original head | Repaired head | Files changed vs `main` | Final CI checks | Recommendation |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| #29 | `dependabot/npm_and_yarn/frontend/angular-app/npm_and_yarn-eff1590ef8` | `e4c4308` | `67d67b5` | `package.json`, `package-lock.json` | 10/10 success | **READY FOR REVIEW** (not merged) |
| #30 | `dependabot/npm_and_yarn/frontend/angular-app/npm_and_yarn-f3b0d25238` | `ef56f3d` | `e6591f2` | `package.json`, `package-lock.json` | 10/10 success | **READY FOR REVIEW** (not merged) |
| #32 | `dependabot/npm_and_yarn/frontend/angular-app/npm_and_yarn-fad1433211` | `a26fa87` | `53a9491` | `package.json`, `package-lock.json` | 10/10 success | **READY FOR REVIEW** (not merged) |

## 2. Per-PR diagnosis and repair

### 2.1 PR #29 - `tar`

**Original PR diagnosis**

- Original commit: `e4c4308` (`chore(deps): bump tar`), tree identical to PR #30 (`git diff origin/pr/29 origin/pr/30` is empty).
- Manifest change was only `@angular/cli` `^21.2.27` -> `^22.3.2`; lockfile changed 604 -> 586 packages with `@angular/cli@22.3.2`, `@angular/build@21.2.27`, framework/compiler `21.2.25`, and **no `tar`, `minimatch` or `glob`** in the lock tree.
- This did not update `tar`; it removed the package by switching to the Angular CLI 22 dependency graph, while mixing CLI 22 with Angular framework/build 21.2.x. Angular CLI 22 also requires Node `^22.22.3 || ^24.15.0 || >=26.0.0` (local Node `v24.13.0` fails `ng version` with exit code 3).
- Original Frontend CI run `53185782917`, job `164699583190` (`Test, Build & Docker Check`) failed at `Install dependencies`. The old run predates the workflow npm 11 pin; local reproduction with npm 10.9.9 reported missing `@emnapi/core@1.11.3`, `@emnapi/runtime@1.11.3` and `chokidar@6.0.1` from the npm 11 lockfile. Even with npm 11, the partial Angular 22 bump is unsupported.

**Repair**

- Added scoped npm override in `frontend/angular-app/package.json`:

```json
"overrides": {
  "tar": "8.2.4"
}
```

- Regenerated `frontend/angular-app/package-lock.json` with npm 11.6.2 from the baseline manifest/lockfile. Exact version changes (604 -> 599 packages; 6 version entries changed):

| Lock entry | Before | After |
| :--- | :--- | :--- |
| `node_modules/tar` | `7.5.24` | `8.2.4` (with `resolved` + SHA-512 `integrity`) |
| `node_modules/@isaacs/fs-minipass` | `4.0.1` | removed (no longer required by `tar@8.2.4`) |
| `node_modules/chownr` | `3.0.0` | removed (no longer required by `tar@8.2.4`) |
| `node_modules/tar/node_modules/yallist` | `5.0.0` | removed (no longer required by `tar@8.2.4`) |
| `node_modules/@emnapi/core` | `1.11.3` | removed (optional peer entry pruned by npm 11 lock refresh) |
| `node_modules/@emnapi/runtime` | `1.11.3` | removed (optional peer entry pruned by npm 11 lock refresh) |

- No other dependency changed; Angular versions remain at baseline (`@angular/core`/compiler `21.2.25`, `@angular/build` `21.2.27`, `@angular/cli` `21.2.34` in lock, `@angular/ssr` `21.2.27`, Vite `7.3.6`).
- Fix commit `67d67b5` (`fix(deps): pin secure tar override and sync lockfile`), preceded by merge of `origin/main` `c866b25` (`2bb386b`) so CI uses the fixed npm pin and Dockerfile.
- Files changed vs `origin/main`: `frontend/angular-app/package.json`, `frontend/angular-app/package-lock.json` only.
- Audit effect: `tar` high severity range `<=8.2.0` cleared; no other audit category changed.

**Compatibility note:** `pacote@21.5.1` and `node-gyp@12.4.0` declare `tar` `^7.x`; there is no fixed 7.x release reported by audit, so `8.2.4` is deliberately applied as a scoped security override. See Section 8.

### 2.2 PR #30 - `minimatch`

**Original PR diagnosis**

- Original commit: `ef56f3d` (`chore(deps): bump minimatch`), tree identical to PR #29.
- Same partial `@angular/cli` `^21.2.27` -> `^22.3.2` bump; `minimatch` was removed indirectly by the Angular CLI 22 tree rather than updated.
- Original Frontend CI run `53185783789`, job `164699585567`, failed at `Install dependencies` for the same old npm 10/npm 11 lockfile mismatch; npm 11 still leaves the unsupported Angular CLI 22/framework 21 mix.

**Repair**

- Added scoped npm override in `frontend/angular-app/package.json`:

```json
"overrides": {
  "minimatch": "11.0.33"
}
```

- Regenerated lockfile with npm 11.6.2. Exact version changes (604 -> 603 packages; 5 entries changed):

| Lock entry | Before | After |
| :--- | :--- | :--- |
| `node_modules/minimatch` | `10.2.6` | `11.0.33` (with `resolved` + SHA-512 `integrity`) |
| `node_modules/@isaacs/nonrecursive-glob-match` | absent | `1.1.15` (new dependency of `minimatch@11.0.33`) |
| `node_modules/brace-expansion` | `5.0.12` | `5.1.6` (required by `minimatch@11.0.33`) |
| `node_modules/@emnapi/core` | `1.11.3` | removed (optional peer entry pruned by npm 11 lock refresh) |
| `node_modules/@emnapi/runtime` | `1.11.3` | removed (optional peer entry pruned by npm 11 lock refresh) |

- No Angular or other dependency versions changed; Angular remains on the baseline 21.x set.
- Fix commit `2213cf0` (`Merge remote-tracking branch 'origin/main' into HEAD`) then `e6591f2` (`fix(deps): pin secure minimatch override and sync lockfile`).
- Files changed vs `origin/main`: `frontend/angular-app/package.json`, `frontend/angular-app/package-lock.json` only.
- Audit effect: `minimatch` moderate findings (ranges `7.0.0 - 11.0.7`) cleared.

**Compatibility note:** `glob@13.0.7`, `ignore-walk@8.0.0` and `@tufjs/models@4.1.0` in the baseline tree declare `minimatch` `^10.x`; `11.0.33` is applied as a scoped security override. The source builds and tests pass; unexercised CLI/install lifecycle paths are noted in Section 8.

### 2.3 PR #32 - npm_and_yarn group (`css-what`, `domutils`, `glob`, `vite`)

**Original PR diagnosis**

- Original commit: `a26fa87` (`chore(deps): bump the npm_and_yarn group across 1 directory with 4 updates`).
- Declared Dependabot updates: `css-what` `7.0.0 -> 8.1.0`, `domutils` `3.2.2 -> 4.2.0`, remove `glob`, and `vite` `7.3.6 -> 8.3.8`.
- Actual manifest change bumped `@angular/build` and `@angular/cli` from `^21.2.27` to `^22.3.2`, while `@angular/core`, `@angular/compiler`, `@angular/compiler-cli` stayed at `21.2.25`, `@angular/ssr` stayed at `21.2.27`, and TypeScript stayed `~5.9.2`. Lockfile was 568 packages with `@angular/build@22.3.2`, CLI `22.3.2`, Vite `8.3.8`, `beasties@0.5.5`.
- `@angular/build@22.3.2` peer-requires Angular 22 packages (`@angular/core`/`compiler`/`compiler-cli` `^22.0.0`, `@angular/ssr` `^22.3.2`) and TypeScript `>=6.0 <6.1`; with npm 11.6.2, clean install fails `ERESOLVE` (`Found @angular/compiler@21.2.25`, conflicting Angular 22 peer).
- Original Frontend CI run `53185870238`, job `164699864406` (`Test, Build & Docker Check`) failed at `Install dependencies`. The old workflow also hit the npm 10/npm 11 lockfile mismatch; even after the workflow npm pin, the Angular major incompatibility remains.

**Repair**

- Kept Angular on the existing compatible 21.x baseline (no direct dependency range changes in `package.json`). Added scoped overrides:

```json
"overrides": {
  "beasties": "0.5.7",
  "glob": "15.0.21",
  "vite": "7.3.8"
}
```

- Regenerated lockfile with npm 11.6.2 from the baseline lockfile/manifest. `package-lock.json` changed 21 version entries (604 -> 603 packages):

| Package/entry | Before | After | Reason |
| :--- | :--- | :--- | :--- |
| `vite` | `7.3.6` | `7.3.8` | fixes critical Vite range `7.0.0 - 7.3.7`; stays in Angular 21-compatible Vite 7 line |
| `glob` | `13.0.7` | `15.0.21` | fixes glob range `9.0.0 - 15.0.13`; retained because Angular CLI 21 tree still requires `glob` |
| `beasties` | `0.4.1` | `0.5.7` | brings aligned CSS/HTML optimizer dependency stack for `css-what@8.1.0` / `domutils@4.2.0` |
| `css-what` | `7.0.0` | `8.1.0` | target update; fixes moderate `css-what` range |
| `domutils` | `3.2.2` | `4.2.0` | target update; fixes high `domutils` range |
| `css-select` | `6.0.0` | `7.0.0` | required by `beasties@0.5.7`; fixes high `css-select` finding |
| `htmlparser2` | `10.1.0` | `12.0.0` | required by `beasties@0.5.7`; fixes high `htmlparser2` finding |
| `domhandler` | `5.0.3` | `6.0.2` | aligned with `domutils@4.2.0`/`htmlparser2@12.0.0` |
| `dom-serializer` | `2.0.0` | `3.2.0` | aligned with `domutils@4.2.0` |
| `domelementtype` | `2.3.0` | `3.0.0` | aligned with `domutils@4.2.0`/`domhandler@6.0.2` |
| `entities` | `4.5.0` | `9.0.1` | aligned with `htmlparser2@12.0.0` |
| `htmlparser2/node_modules/entities` | `7.0.1` | `8.1.0` | aligned with `htmlparser2@12.0.0` |
| `boolbase` | `1.0.0` | `2.0.0` | required by `css-select@7.0.0` |
| `nth-check` | `2.1.1` | `3.0.2` | required by `css-select@7.0.0` |
| `glob/node_modules/minimatch` | absent | `11.0.33` | required by `glob@15.0.21`; root `minimatch` remains baseline `10.2.6` until PR #30 |
| `path-scurry` | `2.0.2` | `4.1.8` | required by `glob@15.0.21` |
| `path-scurry/node_modules/lru-cache` | `11.5.3` | removed | no longer needed with `path-scurry@4.1.8` |
| `brace-expansion` | `5.0.12` | `5.1.6` | required by `minimatch@11.0.33` |
| `@isaacs/nonrecursive-glob-match` | absent | `1.1.15` | required by `minimatch@11.0.33` |
| `@emnapi/core` | `1.11.3` | removed | optional peer entry pruned by npm 11 lock refresh |
| `@emnapi/runtime` | `1.11.3` | removed | optional peer entry pruned by npm 11 lock refresh |

- **Why upgrade `beasties` instead of overriding `css-what`/`domutils` directly:** an attempted scoped override of `css-what@8.1.0`, `domutils@4.2.0` and `glob@15.0.21` under the existing `beasties@0.4.1` failed the production build with `TypeError: adapter.isTag is not a function` (incompatible `css-select`/DOM adapter API). Aligning `beasties@0.5.7` with its matching `css-select@7`/`domutils@4`/`htmlparser2@12` stack resolved the build failure.
- **Why Vite stays on 7.3.8:** Angular 22's `@angular/build` pins Vite 8.3.8, but Angular 21's `@angular/build` uses Vite 7.x. Vite `7.3.8` is the patched version in the compatible major and clears the critical advisory. Upgrading to Vite 8 would require a coordinated Angular 22 major migration (framework, compiler, build, CLI, SSR, TypeScript and Node alignment), which is out of scope and would violate the avoid-unnecessary-major-upgrades requirement.
- **Why `glob` remains:** removing `glob` in the original PR was a side effect of moving to Angular CLI 22. On Angular CLI 21, `@npmcli/package-json@7.0.5` and `cacache@20.0.4` require `glob` `^13.0.0`; keeping `glob@15.0.21` as a scoped security override fixes the advisory without a major Angular upgrade.
- Fix commit `53a9491` (`fix(deps): keep Angular 21 compatible and refresh transitive deps`), preceded by merge of `origin/main` `c866b25` (`74424c9`).
- Files changed vs `origin/main`: `frontend/angular-app/package.json`, `frontend/angular-app/package-lock.json` only.
- Audit effect: critical `vite` finding cleared; `css-what`, `domutils`, `glob`, `beasties`, `css-select`, `htmlparser2` findings cleared. Residual dev findings are documented in Section 6.

## 3. Files changed and commit lineage

All three repaired PR heads contain a merge of `origin/main` (`c866b25`) so the branches include the fixed npm 11 workflow pin and Dockerfile from PR #33/#42, followed by one focused fix commit. Diffing each head against `origin/main` shows only:

```text
frontend/angular-app/package.json
frontend/angular-app/package-lock.json
```

| PR | Original commit (ancestor) | Main merge | Fix commit | Lock package count | Changes vs baseline |
| :--- | :--- | :--- | :--- | :--- | :--- |
| #29 | `e4c4308` | `2bb386b` | `67d67b5` | 604 -> 599 | `tar` override + lockfile regeneration |
| #30 | `ef56f3d` | `2213cf0` | `e6591f2` | 604 -> 603 | `minimatch` override + lockfile regeneration |
| #32 | `a26fa87` | `74424c9` | `53a9491` | 604 -> 603 | `beasties`/`glob`/`vite` overrides + lockfile regeneration |

No workflow, Dockerfile, application source, test or compiler configuration file was changed in the repair commits.

## 4. Local validation

Environment: Windows, Node `v24.13.0`, npm `11.6.2`. Local validation was run on worktrees whose `package.json` and `package-lock.json` are byte-identical (SHA-256 verified) to the repaired commits that were pushed. Final CI independently re-ran the same steps on the exact pushed commits.

Commands run per PR:

```text
npm ci --no-audit --no-fund
npx ng test --watch=false
npm run build
npm audit --omit=dev --audit-level=high
npm audit --json
```

Local results:

| PR | `npm ci` | Unit tests (`ng test --watch=false`) | SSR/production build | Production audit (`--omit=dev --audit-level=high`) | Full audit (`npm audit --json`) |
| :--- | :--- | :--- | :--- | :--- | :--- |
| #29 | Exit 0 | 40 files / 77 tests passed | Exit 0; `Application bundle generation complete`; output generated | Exit 0; `found 0 vulnerabilities` | 26 total: 19 moderate, 6 high, 1 critical; `tar` clear |
| #30 | Exit 0 | 40 files / 77 tests passed | Exit 0; `Application bundle generation complete`; output generated | Exit 0; `found 0 vulnerabilities` | 23 total: 15 moderate, 7 high, 1 critical; `minimatch` clear |
| #32 | Exit 0 | 40 files / 77 tests passed | Exit 0; `Application bundle generation complete`; output generated | Exit 0; `found 0 vulnerabilities` | 14 total: 11 moderate, 3 high, 0 critical; `css-what`/`domutils`/`glob`/`vite`/`beasties` clear |

Additional evidence:

- Clean `npm ci` confirmed lockfile/package manifest consistency and integrity checking for all resolved tarballs, including `tar@8.2.4` and `minimatch@11.0.33` (both contain registry `resolved` URLs and SHA-512 `integrity` values).
- `npm audit` was never disabled, and no `--force` or `--legacy-peer-deps` install was used.
- Docker image build and Trivy scan could not be executed locally because the Docker daemon is unavailable on this Windows host; they were validated by GitHub Actions (Section 5).

## 5. GitHub Actions verification on pushed commits

Each repaired branch was pushed to its existing Dependabot PR branch. The latest workflow runs on the pushed heads were inspected through public GitHub Actions/check-run metadata.

| PR | Head SHA pushed | Frontend CI run | Frontend CI jobs | Security Scan run | CodeQL run | Check-runs result |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| #29 | `67d67b51200e3a8adcbc88e5a07e59aa39fb4787` | `53194611712` | `Test, Build & Docker Check` (`164727621091`) success; `Docker Build & Trivy Image Scan` (`164728221908`) success | `53194611642` success | `53194611597` success | 10 total: 10 success, 0 failed, 0 skipped, 0 pending |
| #30 | `e6591f290bb31863945a1b51f86f331b4446040e` | `53194615344` | `Test, Build & Docker Check` (`164727633146`) success; `Docker Build & Trivy Image Scan` (`164728169663`) success | `53194615330` success | `53194615318` success | 10 total: 10 success, 0 failed, 0 skipped, 0 pending |
| #32 | `53a9491699cf40cca8d905707ebcda76a3747617` | `53194620165` | `Test, Build & Docker Check` (`164727649491`) success; `Docker Build & Trivy Image Scan` (`164728299395`) success | `53194620051` success | `53194620045` success | 10 total: 10 success, 0 failed, 0 skipped, 0 pending |

For each PR, all 10 check-runs completed successfully:

- `.github/dependabot.yml`
- `CodeQL`
- `CodeQL Java (api-gateway)`
- `CodeQL Java (auth-service)`
- `CodeQL JavaScript/TypeScript`
- `Docker Build & Trivy Image Scan`
- `Frontend Dependency Scan (npm audit + Trivy)`
- `Test, Build & Docker Check`
- `Trivy Backend Dependency Scan`
- `Trivy Secret Scan (Repository)`

Steps executed successfully in every `Test, Build & Docker Check` job:

1. Checkout repository
2. Setup Node.js 22
3. Pin npm to `packageManager` version (`npm@11.6.2`)
4. Install dependencies (`npm ci`)
5. Run unit tests (Vitest)
6. Build Angular SSR bundle
7. Audit production dependencies (blocking)
8. Audit all dependencies (informational, dev tooling)
9. Docker build check

Steps executed successfully in every `Docker Build & Trivy Image Scan` job: build frontend Docker image, generate CycloneDX SBOM, upload SBOM artifact, scan frontend image with Trivy.

All final workflow runs are application/tooling green; no final-head infrastructure or job failures remain. The earlier failures on the original Dependabot heads were on the old tree/old workflow and are not present on the repaired heads.

## 6. Security audit results

Baseline `origin/main` (`c866b25`, frontend lockfile): production audit `0 vulnerabilities`; full audit (including dev tooling) **27 vulnerabilities**: 19 moderate, 7 high, 1 critical. The critical finding is `vite` (`7.0.0 - 7.3.7`); targeted highs include `domutils` and `htmlparser2`; other baseline findings include `tar`, `css-what`, `glob`, `minimatch`, `beasties`, `parse5`, `undici` and several moderate transitive entries.

| PR | Production audit | Full audit count after repair | Target changes verified clear | Remaining notable dev-tooling findings (not fixed by this PR) |
| :--- | :--- | :--- | :--- | :--- |
| #29 | 0 vulnerabilities (exit 0) | 26 total: 19 moderate, 6 high, 1 critical | `tar` | Critical `vite`; high `beasties`, `css-select`, `domutils`, `htmlparser2`, `parse5`, `undici`; moderate `minimatch`, `glob`, `css-what`, etc. |
| #30 | 0 vulnerabilities (exit 0) | 23 total: 15 moderate, 7 high, 1 critical | `minimatch` | Critical `vite`; high `tar`, `beasties`, `css-select`, `domutils`, `htmlparser2`, `parse5`, `undici`; moderate `glob`, `css-what`, etc. |
| #32 | 0 vulnerabilities (exit 0) | 14 total: 11 moderate, 3 high, 0 critical | `css-what`, `domutils`, `glob`, `vite`, `beasties`, `css-select`, `htmlparser2` | High `parse5`, `tar`, `undici`; moderate `minimatch` (root copy), `semver`, `@angular/build`/CLI-related, sigstore/tuf/pacote chain |

After all three PRs are integrated in the recommended order, the targeted `tar`, `minimatch`, `css-what`, `domutils`, `glob`, `vite`, `beasties`, `css-select` and `htmlparser2` findings are cleared. Remaining dev-tooling advisories (`parse5`, `undici`, `semver`, sigstore/tuf/pacote and Angular CLI/build notices) are pre-existing and outside these focused updates; they require separate remediation (for example a coordinated Angular 21.2.x patch refresh for `parse5`/`undici` and further dependency review for semver/sigstore). Production dependencies remain at 0 vulnerabilities in every PR.

Note: the workflow's "Audit all dependencies (informational, dev tooling)" step is intentionally `continue-on-error: true`; it does not fail CI while residual dev-tooling advisories remain. Production audit is blocking and passed on every PR. No audit or scan was suppressed or disabled.

## 7. Compatibility, conflicts and safe update order

### Compatibility checks

- All repaired branches retain Angular 21.x package versions/ranges from `main`: framework/compiler/compiler-cli `21.2.x`, `@angular/build@21.2.27`, `@angular/ssr@21.2.27`, CLI `21.2.34` locked from `^21.2.27`; TypeScript remains `~5.9.2` (lock `5.9.3`), satisfying Angular 21 build peer `>=5.9 <6.0`.
- Third-party Angular peer ranges checked against Angular 21:
  - `@ngx-translate/core@18.0.0`: peer `@angular/core`/`common >=18` - compatible.
  - `@ngx-translate/http-loader@18.0.0`: peer `@angular/core`/`common >=18`, `@ngx-translate/core >=18` - compatible.
  - `ngx-umami@1.3.0`: peer `@angular/core`/`common >=17` - compatible.
  - `vitest@4.1.x`: peer Vite `^6 || ^7 || ^8` - Vite `7.3.8` compatible.
- `@angular/build@21.2.27` peers Angular `^21.0.0`, `@angular/ssr@21.2.27`; `@angular/build@21.2.27` pins Vite `7.3.6` and `beasties@0.4.1` exactly, which are overridden to same-major `vite@7.3.8` and aligned `beasties@0.5.7`; both were validated by build, tests and CI. No Angular 22 partial upgrade remains.
- `tar@8.2.4`, `minimatch@11.0.33`, `glob@15.0.21` and `beasties@0.5.7` are outside the declared ranges/pins of some parent packages; this is the deliberate override trade-off explained in Section 8.

### Conflicts and relationships

- Original #29 and #30 had identical trees, so they could not both be independently reviewed/merged as distinct security updates; the repairs now differ only by their focused override and regenerated lockfile.
- All three repaired branches modify the same `frontend/angular-app/package.json` `overrides` block and the same `frontend/angular-app/package-lock.json`. Merging them sequentially without rebasing will create conflicts in both files.
- PR #32 and PR #30 interact in the lockfile: #32 adds `glob@15.0.21`, which brings a nested `minimatch@11.0.33` while root `minimatch` stays vulnerable `10.2.6`; merging #30's root `minimatch@11.0.33` override afterward should remove the duplicate/nested vulnerable copy when the lockfile is regenerated.
- Other open Dependabot PRs that touch `frontend/angular-app/package-lock.json` (for example the previously audited Angular group #40 and `@ngx-translate/http-loader` #41) also overlap this lockfile; whichever merges later must be rebased and its lockfile regenerated. These three repaired branches intentionally keep unrelated direct dependencies (`@ngx-translate/*`, `ngx-umami`) at baseline versions to stay focused.

### Safe update order

1. **PR #32 first** - clears the critical Vite advisory and the high `css-what`/`domutils` advisories while keeping Angular 21. After merge, add `beasties`, `glob`, `vite` overrides to `main`.
2. **PR #29 second** - rebase onto updated `main` (preserving existing overrides), add `tar: 8.2.4`, regenerate the lockfile, and re-run validation. Clears the high `tar` advisory.
3. **PR #30 last** - rebase onto updated `main` (preserving `beasties`, `glob`, `vite`, `tar` overrides), add `minimatch: 11.0.33`, regenerate the lockfile, and re-run validation. Clears the remaining `minimatch` findings and deduplicates `glob`'s nested minimatch where possible.

For each rebase after a prior merge, run `npm install --package-lock-only --no-audit --no-fund` (or equivalent npm 11 lockfile regeneration), inspect the resulting combined overrides and versions, then run the full local validation and wait for all GitHub Actions checks on the new head before approval. A valid alternative is #29 -> #30 -> #32 if maintainers want to land the smaller security patches first, but it delays the critical Vite fix; either way, all three must be sequentially rebased and re-verified.

## 8. Limitations and caveats

- **Scoped semver overrides require maintainer acceptance.** `tar@8.2.4` is outside `pacote@21.5.1`/`node-gyp@12.4.0`'s `^7` range, `minimatch@11.0.33` is outside `glob@13.0.7`/`ignore-walk@8.0.0`/`@tufjs/models@4.1.0`'s `^10` ranges, `glob@15.0.21` is outside `@npmcli/package-json@7.0.5`/`cacache@20.0.4`'s `^13` range, and `beasties@0.5.7` is outside `@angular/build@21.2.27`'s exact `0.4.1` pin. These are deliberate, audited security overrides because no fixed release exists inside the parent ranges on Angular 21; they passed clean install, unit tests, SSR/production build and CI. However, rarely exercised CLI paths (for example `ng add`/`ng update` registry extraction via `pacote`, native rebuild via `node-gyp`, and edge-case CSS optimizer behavior) were not interactively exercised beyond build/test coverage. If maintainers do not accept a major override, the alternative is a coordinated parent/toolchain upgrade (Angular 22 requiring framework/compiler/build/CLI/SSR/TypeScript/Node synchronization) as a separate major migration PR.
- **Residual dev-tooling vulnerabilities:** full audits still report pre-existing moderate/high dev-tooling advisories (see Section 6). Production audit is 0 for all three, but the repository is not yet at a zero full-audit state; follow-up updates are required for `parse5`, `undici`, `semver`, sigstore/tuf/pacote and Angular tooling notices.
- **Lockfile normalization:** optional peer entries `@emnapi/core@1.11.3` and `@emnapi/runtime@1.11.3` were pruned by the npm 11 lockfile refresh on all three branches. They are optional peers of `@napi-rs/wasm-runtime`, not production runtime dependencies; clean install and build passed. Reviewers should be aware that these entries disappear from the lockfile.
- **Docker validation:** local Docker daemon is unavailable (`npipe` unavailable), so Docker build and Trivy image scan were verified on GitHub Actions, not locally. Both jobs passed on all three final heads.
- **GitHub API / merge limitations:** no authenticated `gh` CLI/API token is available in this environment; PRs were updated by pushing to their existing Dependabot branches, and no PR was merged or closed. Raw job log download endpoints require authentication, so GitHub Actions verification used public run/job/check-run metadata and local reproduction; all check conclusions and steps were inspected.
- **Local Node version:** local Node is `v24.13.0`, which is below Angular CLI 22's minimum. This is irrelevant to the repaired Angular 21 baseline, which was validated locally and on CI Node 22; it is noted because the original partial Angular CLI 22 branches failed `ng version` locally with exit code 3.
- **Test coverage:** existing unit tests (40 files / 77 tests) and SSR/production build pass, but there is no browser end-to-end or visual-regression suite; the CSS optimizer/beasties changes were validated by build and CI, not pixel-diff testing.

## 9. Final status and recommendation

| PR | Status | Evidence summary |
| :--- | :--- | :--- |
| #29 | **READY FOR REVIEW** (not merged) | Head `67d67b5`; `tar@8.2.4` with integrity; local `npm ci`, 77 tests, SSR build, prod audit 0, full audit `tar` clear; 10/10 GitHub checks success including Docker/Trivy/CodeQL/Security Scan |
| #30 | **READY FOR REVIEW** (not merged) | Head `e6591f2`; `minimatch@11.0.33` with integrity; local clean install, 77 tests, SSR build, prod audit 0, full audit `minimatch` clear; 10/10 GitHub checks success |
| #32 | **READY FOR REVIEW** (not merged) | Head `53a9491`; Angular 21 preserved; `css-what@8.1.0`, `domutils@4.2.0`, `glob@15.0.21`, `vite@7.3.8`, aligned `beasties@0.5.7`; local clean install, 77 tests, SSR build, prod audit 0, target audits clear; 10/10 GitHub checks success |

**Recommendation:** review and merge in the safe order **#32 -> #29 -> #30**, rebasing and regenerating the lockfile at each step, with explicit maintainer acceptance of the scoped security overrides documented in Section 8. Do not merge any branch as-is without rebasing if another has already landed; do not merge as a substitute for the residual dev-tooling follow-up in Section 6. The report itself is on `docs/dependabot-pr-repair-report` based on `origin/main` `c866b25`; no merge to `main` was performed.
