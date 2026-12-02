# ai4j-plugin-github-ops

- **Coordinates**: `io.github.lnyo-cly.community:ai4j-plugin-github-ops:1.0.0`
- **Extension ID**: `github-ops`
- **Capabilities**: `tool` (`github_repo_inspect`) · `command` (`/github-ops <owner/repo> [info|issues|pulls|releases]`) · `skill` (`github-ops`) · `prompt` (`github-ops-triage`)
- **Env vars**: Optional `GITHUB_TOKEN` (public repos work keyless)
- **Min AI4J**: `2.6.0` (JDK 8+)

Pure-JDK GitHub REST API inspector for repositories, open issues, pull requests, and published releases.
