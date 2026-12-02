---
name: jina-reader
description: Fetch any public web page as clean LLM-friendly Markdown using Jina Reader (r.jina.ai).
---

# Jina Reader Skill

Use `plugin__jina-reader__jina_read_url` whenever you need the full readable Markdown body of an online documentation page, blog post, release note, or issue link.

## Guidelines
- Pass a valid `http://` or `https://` URL.
- Set `maxChars` (default 16000) when reading very long pages so context stays focused.
- Cite the source URL when summarizing retrieved content.
- Works out of the box without an API key; set `JINA_API_KEY` only if higher rate limits are required.
