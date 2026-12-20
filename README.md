# DocuFlow PDF

**A free, ad-free PDF reader, editor and converter for Android.**

No ads, no trackers, no analytics, no account. Your documents stay on your device.

<p align="center">
  <img src="docs/screenshots/files.png" width="200" alt="File list">
  <img src="docs/screenshots/tools.png" width="200" alt="Tools">
  <img src="docs/screenshots/viewer.png" width="200" alt="PDF viewer">
  <img src="docs/screenshots/editor.png" width="200" alt="PDF editor">
</p>

Most free PDF apps make you watch ads after every action or lock basic tools behind a subscription. DocuFlow PDF does the same everyday jobs (reading, signing, merging, converting) with **no ads and no paywall**.

## Features

### Read
- Open **PDF, Word (.docx), Excel (.xlsx), PowerPoint (.pptx), TXT and CSV** files
- Continuous scroll or page-by-page, vertical or horizontal
- Pinch and double-tap zoom, full screen, jump to page
- Night mode and a **reflow mode** for easy reading on small screens
- Bookmarks, table of contents and remembered reading position
- Full-text search with highlighted results
- **Read aloud** (text-to-speech) with speed control
- Password-protected PDFs

### Convert
- Image to PDF (page size, margins, reorder)
- **Scan to PDF** with the camera: crop, rotate, and enhance, grayscale or B&W filters
- PDF to images (PNG/JPG)
- Word, Excel, PowerPoint and text to PDF
- PDF to Word (text content)

### Edit
- Draw with a pen; highlight, underline and strikethrough text
- Add text, shapes, images and **signatures** (draw once, reuse)
- Edit existing text (cover-and-replace), whiteout, eraser
- Undo and redo
- **Fill PDF forms** (text fields, checkboxes, dropdowns), with optional flattening
- Insert blank pages, images or other PDFs
- Create new PDFs with blank, lined, grid or dotted pages

### Manage
- **Merge** and **split** (every N pages, by ranges, or extract pages)
- **Compress** PDFs (three levels, with before/after size)
- Add or remove a password
- Organize pages: rotate, reorder, duplicate, delete, extract
- Recent files, favorites, sorting and search
- Share, rename, print, delete, open with another app

### AI assistant (optional)
Summarize, list key points, make a mind map or outline, translate (16 languages), rewrite, shorten or expand, check grammar, find sensitive information, or ask questions about a document.

AI features are **off by default** and use your own [Anthropic API key](https://console.anthropic.com/), which is stored only on your device. Document text is sent to the Anthropic API only when you run an AI action yourself.

## Privacy

- No ads, no ad SDKs, no analytics, no crash reporters, no tracking
- No sign-in or account
- All PDF and Office processing happens **on the device**
- The only network use is the optional AI assistant, and only when you use it

## Install

1. Download the APK from the [Releases](../../releases) page, or build it yourself (see below).
2. Open it on your phone and allow installing from this source if Android asks.
3. On first launch, allow **"All files access"** so the app can list your documents.

Requires **Android 8.0 (API 26) or newer**.

## Build from source

Requirements: JDK 17 and the Android SDK (platform 35, build-tools 35.0.0).

```bash
git clone <this repository>
cd DocuFlowPDF
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Run the instrumentation tests on a device or emulator:

```bash
./gradlew connectedDebugAndroidTest
```

> Note: the `release` build type is signed with the debug key for convenience. Use your own signing config before publishing to an app store.

## Tech stack

- **Kotlin** and **Jetpack Compose** (Material 3), Navigation Compose
- [`android.graphics.pdf.PdfRenderer`](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer) for fast page rendering
- [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) for merge, split, encryption, forms, text extraction and stamping
- A small built-in parser for DOCX, XLSX and PPTX (no heavy Office libraries)
- [Anthropic Java SDK](https://github.com/anthropics/anthropic-sdk-java) for the optional AI assistant
- Android TextToSpeech for read aloud

### Project layout

```
app/src/main/java/com/docuflow/pdf/
├── ai/        AI client (Anthropic API)
├── data/      File scanning, preferences, recents, bookmarks
├── office/    DOCX/XLSX/PPTX parser, HTML and PDF rendering, DOCX writer
├── pdf/       Page renderers, PDF operations, image utilities
├── ui/
│   ├── home/      File list, recents, favorites, tools, settings
│   ├── viewer/    PDF viewer, search, outline, read aloud
│   ├── editor/    Annotation editor and signature pad
│   ├── tools/     Converters, merge/split/compress, organize, forms
│   ├── scan/      Camera scanner
│   ├── ai/        AI assistant screen
│   └── office/    Office document viewer
└── util/      File helpers (share, print, open with)
```

## Known limitations

- Legacy binary formats (`.doc`, `.xls`, `.ppt`) are not supported yet.
- "Edit text" covers the original text and places new text on top; it does not rewrite the PDF's text objects.
- PDF to Word exports the text content, not the exact layout.
- Office rendering covers common formatting (headings, bold and italic, lists, tables, images), not every feature.

## Contributing

**Pull requests are welcome!** Bug fixes, new features, translations, UI polish and tests all help. See [CONTRIBUTING.md](CONTRIBUTING.md) to get started, or open an issue to discuss an idea first.

Some ideas:
- Support for legacy `.doc` / `.xls` / `.ppt` files
- OCR for scanned documents
- Automatic page edge detection in the scanner
- More translations (the app currently ships in English and Turkish)
- Tablet and foldable layouts

## Built with Claude

This app was built with [Claude](https://claude.ai) by Anthropic, using **Claude Code**: from the project setup and all of the Kotlin code to the tests and this README.

## License

[MIT](LICENSE)
