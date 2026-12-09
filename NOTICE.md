# NOTICE

This project adapts layout, strings and styling from

**Hermes Conduit for iOS**, © 2026 kaishi00, MIT License.

Source: https://github.com/kaishi00/hermes-conduit

The MIT License applies to the adapted portions:

```
MIT License

Copyright (c) 2026 kaishi00

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Icons

The thin-outline glyphs in
`app/src/main/java/app/conduit/android/ui/ConduitIcons.kt` are drawn for this
port on a 24 pt grid in the stroke style of **Lucide**
(https://lucide.dev), several of them (copy, pencil, speaker, quote) following
Lucide's geometry. Their comments name the SF Symbol each one stands in for,
only to say which iOS glyph it replaces: no Apple artwork is copied or traced.

The Lucide icons are used under the ISC License:

```
ISC License

Copyright (c) 2026, Lucide Contributors

Permission to use, copy, modify, and/or distribute this software for any
purpose with or without fee is hereby granted, provided that the above
copyright notice and this permission notice appear in all copies.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES
WITH REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF
MERCHANTABILITY AND FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR
ANY SPECIAL, DIRECT, INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES
WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS, WHETHER IN AN
ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF
OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THIS SOFTWARE.
```

## Libraries

Conduit also uses open-source libraries (AndroidX and Jetpack Compose, OkHttp,
Coil, Tink, Firebase Cloud Messaging, the Kotlin and kotlinx libraries,
multiplatform-markdown-renderer), most of them under the Apache License 2.0.
Their licenses are available from each project's repository.
