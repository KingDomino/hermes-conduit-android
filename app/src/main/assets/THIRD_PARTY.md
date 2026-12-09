# Third-party assets bundled in app/src/main/assets

## KaTeX
- Source: https://github.com/KaTeX/KaTeX (npm package `katex`)
- Version: 0.19.1
- License: MIT (https://github.com/KaTeX/KaTeX/blob/main/LICENSE)
- Files: katex/katex.min.js, katex/katex.min.css, katex/fonts/* (60 font files)
- Used for rendering math (`$…$`, `$$…$$`, `\(...\)`, `\[…\]`).

## Mermaid
- Source: https://github.com/mermaid-js/mermaid (npm package `mermaid`)
- Version: 12.4.0
- License: MIT (https://github.com/mermaid-js/mermaid/blob/develop/LICENSE)
- Files: mermaid/mermaid.min.js
- Used for rendering Mermaid diagrams.

## noVNC (Bot Screen viewer)
- Source: https://github.com/novnc/noVNC (npm package `@novnc/novnc`, https://registry.npmjs.org/@novnc/novnc/-/novnc-1.7.0.tgz)
- Version: 1.7.0
- License: MPL-2.0 (https://github.com/novnc/noVNC/blob/master/LICENSE.txt); the library's source is at the link above.
- Files: botscreen/viewer.html, the viewer page Hermes Conduit for iOS ships (noVNC bundled with kaishi00's small bridge, MIT), copied unchanged.
  The page talks to the app through `window.webkit.messageHandlers.screen.postMessage`; Android defines that name in front of the page
  (`ui/BotScreenView.kt`), so the file stays as it is.
- Used for watching and taking over a bot's screen.

## iOS reference app
- Conduit for iOS is MIT-licensed (© 2026 kaishi00). Strings and behavior copied from /tmp/hc.
- See NOTICE.md at project root (if present).