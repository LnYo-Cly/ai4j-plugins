---
name: github-ops
description: Inspect GitHub repository metadata, issues, pull requests, and releases via the GitHub REST API.
---

# GitHub Ops Skill

Use `plugin__github-ops__github_repo_inspect` to check repository status, triage open issues/PRs, or verify published releases.

## Guidelines
- Specify `repo` in `owner/name` format (e.g. `LnYo-Cly/ai4j`).
- Choose `action`: `info` (default), `issues`, `pulls`, or `releases`.
- Works read-only on public repos without a token; set `GITHUB_TOKEN` for private repositories or higher rate limits.
