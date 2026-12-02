# ai4j-plugin-jina-reader

- **Coordinates**: `io.github.lnyo-cly.community:ai4j-plugin-jina-reader:1.0.0`
- **Extension ID**: `jina-reader`
- **Capabilities**: `tool` (`jina_read_url`) · `command` (`/jina-read <url>`) · `skill` (`jina-reader`) · `prompt` (`jina-reader-summary`)
- **Env vars**: Optional `JINA_API_KEY` (works keyless out of the box)
- **Min AI4J**: `2.6.0` (JDK 8+)

Fetches any public `http://` or `https://` web page as clean LLM-friendly Markdown via [Jina Reader](https://r.jina.ai/).
