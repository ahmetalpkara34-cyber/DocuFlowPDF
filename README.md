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
- Open **PDF, Word (.docx, .doc), Excel (.xlsx, .xls), PowerPoint (.pptx, .ppt), TXT and CSV** files
- Continuous scroll or page-by-page, vertical or horizontal
- Pinch and double-tap zoom, full screen, jump to page
- **Night mode**: dims the whole page to a soft grey that is easy on the eyes in the dark, without turning photos or colours into negatives
- **Reflow mode** for easy reading on small screens
- **Spreadsheets that look like Excel**: one tab per sheet, real column widths and row heights, colours and theme colours, borders, merged and rotated cells, number and date formats, pictures and logos, check boxes, conditional formatting, table styles and frozen header rows; hidden sheets, rows and columns stay hidden
- Bookmarks, table of contents and remembered reading position
- Full-text search with highlighted results
- **Read aloud** (text-to-speech) with speed control
- Password-protected PDFs
- Form fields, signature boxes, and highlights or notes added in other apps are shown on the page

### Convert
- Image to PDF (page size, margins, reorder)
- **Scan to PDF** with the camera: automatic page edge detection and straightening, rotate, enhance, grayscale or B&W filters
- **OCR**: turn scans and photos into searchable PDFs with selectable text (on device, Latin-script languages)
- PDF to images (PNG/JPG)
- Word, Excel, PowerPoint and text to PDF
- PDF to Word, keeping headings, bold and italic, colors, alignment and images

### Edit
- Draw with a pen; highlight, underline and strikethrough text
- Add text, shapes, images and **signatures** (draw once, reuse)
- **Digital signatures**: sign PDFs with a PIN-protected certificate (create one in the app or import a .p12/.pfx) and verify signatures
- **Edit existing text** for real: tap a paragraph and type. The text inside the PDF is rewritten, with no white box laid over it: lines re-wrap within the paragraph, justified paragraphs stay justified, and the original font, size and colour are kept. If the document's font lacks a letter you type, a matching look-alike font (Liberation Sans, Serif or Mono) is used
- Whiteout and eraser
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

- **Side panel while you read:** tap **AI** in the PDF reader and the assistant slides in beside the page (on tablets and in landscape it sits next to the PDF). Summaries, outlines and answers mention the pages they come from, like *(p. 3)*: tap one to jump there.
- **Translate on the PDF itself:** each paragraph, heading, list item and table cell is found on the page, its original text is removed, and the translation is written in the same place with the same size, colour and alignment, keeping pictures and layout. It is saved as a new PDF, and a switch at the top flips between the original and the translation. Languages written in Latin or Cyrillic letters are drawn on the page; others (Arabic, Chinese, Hindi, Japanese, Korean) are shown as text in the panel.

**Works without an account or key:** summary, key points, mind map, outline, shorten, translation, the sensitive-information check and questions run **on your phone**. These are basic: summaries pick the most important sentences from the document rather than writing new ones. Translation uses Google ML Kit and downloads each language's model (about 30 MB) the first time you use it.

**Smarter results, free, with Google Gemini:** create a free API key at [Google AI Studio](https://aistudio.google.com/apikey) and paste it in **Settings → AI assistant → Gemini (free)**. You get better summaries and answers, and rewrite, refine, expand and grammar check. If Gemini is busy or out of free quota, the app tries other Gemini models and finally falls back to the on-device result. Note: on Google's free tier, Google may use the text you send to improve its products, and its reviewers may read it, so don't use it for confidential documents.

**Best results with Claude (paid):** or add your own [Anthropic API key](https://console.anthropic.com/) under **Claude** in the same place.

API keys are stored only on your device. Document text is sent to the AI service only when you run an AI action yourself.

## Privacy

- No ads, no ad SDKs, no analytics, no crash reporters, no tracking
- No sign-in or account
- All PDF and Office processing happens **on the device**
- The only network use is the optional online AI (Gemini or Claude, only when you use it) and the one-time download of translation models

## Install

1. **[Download DocuFlowPDF.apk](https://github.com/ahmetalpkara34-cyber/DocuFlowPDF/raw/apk/DocuFlowPDF.apk)** (for almost all phones: 64-bit ARM), or build it yourself (see below).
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
# APKs (one per CPU type): app/build/outputs/apk/debug/app-<abi>-debug.apk
```

Run the instrumentation tests on a device or emulator:

```bash
./gradlew connectedDebugAndroidTest
```

> Note: the `release` build type is signed with the debug key for convenience. Use your own signing config before publishing to an app store.

## Tech stack

- **Kotlin** and **Jetpack Compose** (Material 3), Navigation Compose
- [`android.graphics.pdf.PdfRenderer`](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer) for fast page rendering
- [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) for merge, split, encryption, forms, text extraction, text editing and stamping
- [Bouncy Castle](https://www.bouncycastle.org/) for digital signatures
- [Liberation fonts](https://github.com/liberationfonts/liberation-fonts) as look-alike fonts when a PDF's own font lacks a letter
- [Google ML Kit](https://developers.google.com/ml-kit) for on-device text recognition (OCR), language detection and translation
- A small built-in parser for DOCX, XLSX and PPTX and the legacy DOC, XLS and PPT formats (no heavy Office libraries)
- [Anthropic Java SDK](https://github.com/anthropics/anthropic-sdk-java) for the optional AI assistant
- Android TextToSpeech for read aloud

### Project layout

```
app/src/main/java/com/docuflow/pdf/
├── ai/        AI client (Anthropic API) and on-device AI
├── data/      File scanning, preferences, recents, bookmarks
├── office/    Office parsers (new and legacy formats), HTML and PDF rendering, PDF to Word
├── pdf/       Page renderers, PDF operations, text detection and editing, translation, signatures, OCR, edge detection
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

- **Digital signatures are not qualified e-signatures.** Certificates made in the app are self-signed: they prove a document hasn't changed since signing, but they are not legally equivalent to a qualified electronic signature (for example Turkey's *e-imza*), which needs a smart card or USB token from an accredited provider. Imported .p12/.pfx certificates are supported.
- On scanned pages (text recognized with OCR), and for text nested more than one level deep inside reusable page objects, the old letters can't be taken out of the PDF: they are covered with the page's own background colour and the new text is written on top.
- PDF to Word rebuilds paragraphs, headings and images; complex layouts such as multiple columns or floating text boxes are simplified.
- OCR recognizes Latin-script languages only (English, Turkish, German, French and so on).
- Office rendering covers common formatting (headings, bold and italic, lists, tables, images), not every feature. Numbered lists in legacy `.doc` files are shown with bullets.
- The on-device AI is basic; Gemini (free key) and Claude (paid key) give much better results.
- Translating a PDF in place needs real text: scanned pages need OCR first. Long translations are shrunk to fit their space.
- So far the app has been tested on the Android emulator, not on many real phones. Bug reports are very welcome.

## Contributing

**Pull requests are welcome!** Bug fixes, new features, translations, UI polish and tests all help. See [CONTRIBUTING.md](CONTRIBUTING.md) to get started, or open an issue to discuss an idea first.

Some ideas:
- OCR for more scripts (Arabic, Chinese, Cyrillic, ...)
- Better layout in PDF to Word (columns, text boxes)
- Testing on real devices and fixing what breaks
- More translations (the app currently ships in English and Turkish)
- Tablet and foldable layouts

## Built with Claude

This app was built with [Claude](https://claude.ai) by Anthropic, using **Claude Code**: from the project setup and all of the Kotlin code to the tests and this README.

## License

[MIT](LICENSE). The bundled Liberation fonts in `app/src/main/assets/fonts` are under the SIL Open Font License 1.1 (see `LICENSE-Liberation.txt` in that folder).
