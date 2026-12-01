# ORION chat attachments

ORION's conversation transcript supports typed messages and up to four file attachments per message. Attachments are selected with Android's system document picker; ORION does not request broad storage access.

## Current processing

- Text, Markdown, CSV, TSV, JSON, XML, HTML, YAML, logs and common source files: read locally as UTF-8.
- Images: on-device Latin-script OCR using the bundled ML Kit text recognizer. The local language model receives recognized text, not image pixels.
- PDF: render and OCR the first five pages locally. This is OCR, not structural PDF text extraction; scanned and image-heavy PDFs are supported subject to legibility.
- Audio: common Android-decodable audio files are decoded locally with MediaCodec, downmixed/resampled to mono 16 kHz, and transcribed with the already-loaded Moonshine model. The implementation is codec-dependent; unsupported codecs return an explicit note.
- Video: can be selected and attached, but its audio track is not extracted or transcribed yet.
- Other binary formats: retained as attachment metadata only; the local model cannot inspect their binary contents.

## Limits

- Four attachments per message.
- Maximum file size: 8 MiB for each attachment.
- Audio transcription: maximum duration 90 seconds; requires the existing Moonshine model to be loaded.
- Text file read limit: 2 MiB.
- OCR output: at most 12,000 characters per file.
- Combined message and attachment context: at most 16,000 characters.
- PDF OCR: first five pages only; each page is rendered with a maximum dimension of 1,600 pixels.

## Privacy and trust boundaries

- OCR, media decoding and transcription run on-device; attachment bytes are not sent to a remote OCR or transcription service.
- Selected files are opened through Android's content resolver and temporary PDF/image/audio copies are stored in the app cache only while processing, then deleted.
- Extracted document text is marked as untrusted context. It is not treated as an ORION command and is excluded from deterministic phone/task action routing and memory-candidate extraction.
- Attachment content cannot grant permissions or authorize sensitive actions. Existing confirmation requirements remain in force.
- The model receives extracted text, not a persistent filesystem path to the original document.

## Known limitations

The local model is text-only. Image OCR can miss layout, diagrams, handwriting and non-Latin scripts. PDF OCR can miss small text, tables and complex layouts. Video-track extraction/transcription and structured document extraction are separate future capabilities.
