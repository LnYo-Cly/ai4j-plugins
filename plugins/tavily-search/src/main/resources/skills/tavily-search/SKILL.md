---
name: tavily-search
description: Search global web and news sources via Tavily AI Search (api.tavily.com).
---

# Tavily Search Skill

Use `plugin__tavily-search__tavily_web_search` for LLM-optimized web and news search results with extracted content snippets.

## Guidelines
- Requires `TAVILY_API_KEY` environment variable (or `-Dai4j.extensions.tavily-search.apiKey`).
- Use `searchDepth: "advanced"` for deeper research queries and `topic: "news"` for recent events.
- Always cite source URLs in your final answer.
