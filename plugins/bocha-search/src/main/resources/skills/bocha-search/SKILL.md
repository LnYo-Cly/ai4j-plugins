---
name: bocha-search
description: Search Chinese and English web sources with Bocha AI Web Search (api.bochaai.com).
---

# Bocha Search Skill

Use `plugin__bocha-search__bocha_web_search` to retrieve fresh Chinese and international web results with summaries and URLs.

## Guidelines
- Requires `BOCHA_API_KEY` environment variable (or `-Dai4j.extensions.bocha-search.apiKey`).
- Use `freshness` (`noLimit`, `oneDay`, `oneWeek`, `oneMonth`, `oneYear`) for time-sensitive queries.
- Cite returned URLs when answering user questions.
