"""Generate the PDFs used to test text detection, in-place translation and real text editing.

The same document is produced the way real PDFs are made, because each program writes text differently:
  text_chrome.pdf  - a web page printed to PDF by Chromium (embedded subset fonts, glyph positioning)
  text_writer.pdf  - a Word document exported by LibreOffice (embedded TrueType subsets, justified lines)
  text_tricky.pdf  - hand-made cases: font size in the page matrix (Tf 1), words placed one by one with
                     no space characters, letters placed one by one, text inside a form XObject,
                     justified text using word spacing (Tw), table-like rows, and a page turned 90 degrees.

Usage:
    pip install reportlab python-docx      # and LibreOffice + Node.js with Playwright (Chromium)
    python scripts/make_text_test_pdfs.py app/src/androidTest/assets            # all three
    python scripts/make_text_test_pdfs.py app/src/androidTest/assets tricky     # only one
"""
import os
import shutil
import subprocess
import sys
import tempfile

from reportlab.lib.enums import TA_JUSTIFY
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle
from reportlab.pdfgen import canvas
from reportlab.platypus import Frame, Paragraph

out = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else ".")
os.makedirs(out, exist_ok=True)

TITLE = "Widerrufsbelehrung"
P1 = ("Sie haben das Recht, binnen vierzehn Tagen ohne Angabe von Gründen diesen Vertrag zu widerrufen. "
      "Die Widerrufsfrist beträgt vierzehn Tage ab dem Tag, an dem Sie oder ein von Ihnen benannter Dritter, "
      "der nicht der Beförderer ist, die letzte Ware in Besitz genommen haben bzw. hat.")
P2 = ("Um Ihr Widerrufsrecht auszuüben, müssen Sie uns (Muster GmbH, Beispielstraße 12, 10115 Berlin, "
      "Telefon: 030 1234567, E-Mail: service@muster-shop.example) mittels einer eindeutigen Erklärung "
      "(z.B. ein mit der Post versandter Brief, Telefax oder E-Mail) über Ihren Entschluss, diesen Vertrag zu "
      "widerrufen, informieren. Sie können dafür das beigefügte Muster-Widerrufsformular verwenden, das jedoch "
      "nicht vorgeschrieben ist.")
P3 = ("Zur Wahrung der Widerrufsfrist reicht es aus, dass Sie die Mitteilung über die Ausübung des "
      "Widerrufsrechts vor Ablauf der Widerrufsfrist absenden.")
H2 = "Folgen des Widerrufs"
P4 = ("Wenn Sie diesen Vertrag widerrufen, haben wir Ihnen alle Zahlungen, die wir von Ihnen erhalten haben, "
      "einschließlich der Lieferkosten (mit Ausnahme der zusätzlichen Kosten, die sich daraus ergeben, dass Sie "
      "eine andere Art der Lieferung als die von uns angebotene, günstigste Standardlieferung gewählt haben), "
      "unverzüglich und spätestens binnen vierzehn Tagen ab dem Tag zurückzuzahlen, an dem die Mitteilung über "
      "Ihren Widerruf dieses Vertrags bei uns eingegangen ist. Für diese Rückzahlung verwenden wir dasselbe "
      "Zahlungsmittel, das Sie bei der ursprünglichen Transaktion eingesetzt haben, es sei denn, mit Ihnen wurde "
      "ausdrücklich etwas anderes vereinbart; in keinem Fall werden Ihnen wegen dieser Rückzahlung Entgelte berechnet.")
P5 = ("Wir können die Rückzahlung verweigern, bis wir die Waren wieder zurückerhalten haben oder bis Sie den "
      "Nachweis erbracht haben, dass Sie die Waren zurückgesandt haben, je nachdem, welches der frühere Zeitpunkt ist.")
LIST = ["Die Kosten der Rücksendung tragen wir.",
        "Bitte verwenden Sie nach Möglichkeit die Originalverpackung.",
        "Beschädigte Ware melden Sie bitte innerhalb von drei Tagen."]
H3 = "Ausschluss des Widerrufsrechts"
C1 = ("Das Widerrufsrecht besteht nicht bei Verträgen zur Lieferung versiegelter Waren, die aus Gründen des "
      "Gesundheitsschutzes oder der Hygiene nicht zur Rückgabe geeignet sind, wenn ihre Versiegelung nach der "
      "Lieferung entfernt wurde.")
C2 = ("Es besteht ferner nicht bei Verträgen zur Lieferung von Waren, die nach Kundenspezifikation angefertigt "
      "werden oder eindeutig auf die persönlichen Bedürfnisse des Verbrauchers zugeschnitten sind.")
TABLE = [["Artikel", "Menge", "Preis"], ["Duftset Classic", "1", "29,95 €"], ["Pflegecreme", "2", "12,50 €"]]
H4 = "Muster-Widerrufsformular"
P6 = ("Wenn Sie den Vertrag widerrufen wollen, dann füllen Sie bitte dieses Formular aus und senden Sie es "
      "zurück. Das Formular ist nicht vorgeschrieben; eine eindeutige Erklärung genügt.")
END = "-Ende der Widerrufsbelehrung-"


def chrome_pdf(path):
    li = "".join(f"<li>{x}</li>" for x in LIST)
    rows = "".join("<tr>" + "".join(f"<td>{c}</td>" for c in r) + "</tr>" for r in TABLE)
    html = f"""<!DOCTYPE html><html><head><meta charset="utf-8"><style>
@page {{ size: A4; margin: 22mm 20mm; }}
body {{ font-family: Arial, 'Liberation Sans', sans-serif; font-size: 10pt; color: #111; }}
p {{ text-align: justify; margin: 0 0 9pt; line-height: 1.25; }}
h1 {{ font-size: 15pt; margin: 0 0 10pt; }} h2 {{ font-size: 11pt; margin: 14pt 0 6pt; }}
.band {{ background: #ffe98c; color: #1a3fb3; padding: 4pt 6pt; }}
.blue {{ color: #1f3b8c; }}
.cols {{ column-count: 2; column-gap: 28pt; }}
table {{ border-collapse: collapse; margin-top: 10pt; }} td {{ border: 0.5pt solid #888; padding: 3pt 8pt; }}
</style></head><body>
<h1 class="band">{TITLE}</h1><h2>Widerrufsrecht</h2>
<p>{P1}</p><p>{P2}</p><p>{P3}</p><h2>{H2}</h2><p>{P4}</p><p class="blue">{P5}</p><ul>{li}</ul>
<h2>{H3}</h2><div class="cols"><p>{C1}</p><p>{C2}</p></div><table>{rows}</table>
<h2 style="page-break-before: always">{H4}</h2><p>{P6}</p><p><b>{END}</b></p>
</body></html>"""
    tmp = tempfile.mkdtemp()
    with open(os.path.join(tmp, "doc.html"), "w", encoding="utf-8") as f:
        f.write(html)
    js = ("const {chromium}=require('playwright');(async()=>{const b=await chromium.launch();const p=await b.newPage();"
          f"await p.goto('file://{tmp}/doc.html');await p.pdf({{path:'{path}',format:'A4',printBackground:true,preferCSSPageSize:true}});"
          "await b.close()})()")
    subprocess.run(["node", "-e", js], check=True)
    shutil.rmtree(tmp)


def writer_pdf(path):
    from docx import Document
    from docx.enum.text import WD_ALIGN_PARAGRAPH
    from docx.shared import Pt, RGBColor
    d = Document()
    st = d.styles["Normal"]; st.font.name = "Arial"; st.font.size = Pt(10)

    def para(text, bold=False, size=None, color=None, justify=True):
        p = d.add_paragraph()
        r = p.add_run(text); r.bold = bold
        if size: r.font.size = Pt(size)
        if color: r.font.color.rgb = RGBColor(*color)
        if justify: p.alignment = WD_ALIGN_PARAGRAPH.JUSTIFY
        return p

    para(TITLE, bold=True, size=15, color=(0x1a, 0x3f, 0xb3), justify=False)
    para("Widerrufsrecht", bold=True, size=11, justify=False)
    for t in (P1, P2, P3):
        para(t)
    para(H2, bold=True, size=11, justify=False)
    para(P4)
    para(P5, color=(0x1f, 0x3b, 0x8c))
    for x in LIST:
        d.add_paragraph(x, style="List Bullet")
    para(H3, bold=True, size=11, justify=False)
    for t in (C1, C2):
        para(t)
    tb = d.add_table(rows=len(TABLE), cols=3); tb.style = "Table Grid"
    for i, r in enumerate(TABLE):
        for j, c in enumerate(r):
            tb.cell(i, j).text = c
    d.add_page_break()
    para(H4, bold=True, size=11, justify=False)
    para(P6)
    para(END, bold=True, justify=False)
    tmp = tempfile.mkdtemp()
    d.save(os.path.join(tmp, "doc.docx"))
    subprocess.run(["soffice", "--headless", "--convert-to", "pdf", "--outdir", tmp, os.path.join(tmp, "doc.docx")],
                   check=True, capture_output=True)
    shutil.copy(os.path.join(tmp, "doc.pdf"), path)
    shutil.rmtree(tmp)


def tricky_pdf(path):
    c = canvas.Canvas(path, pagesize=A4)
    W, H = A4
    # 1. Font size given by the page matrix, with a text font size of 1 (as some programs write it).
    c.saveState(); c.translate(56, 780); c.scale(10, 10)
    t = c.beginText(0, 0); t.setFont("Helvetica", 1); t.setLeading(1.25)
    for line in ["Dieser Absatz wurde mit skalierter Schrift geschrieben, wie es manche",
                 "Programme tun: die Schriftgröße steht nicht im Textbefehl, sondern in",
                 "der Transformationsmatrix der Seite."]:
        t.textLine(line)
    c.drawText(t); c.restoreState()
    # 2. Words placed one by one, without space characters between them.
    x = 56
    for w in "Wörter ohne Leerzeichen werden einzeln gesetzt".split():
        c.setFont("Helvetica", 11); c.drawString(x, 700, w); x += c.stringWidth(w, "Helvetica", 11) + 3.2
    # 3. Letters placed one by one.
    x = 56
    for ch in "Einzeln gesetzte Buchstaben":
        c.setFont("Helvetica", 11); c.drawString(x, 670, ch); x += c.stringWidth(ch, "Helvetica", 11)
    # 4. Text inside a form XObject.
    c.beginForm("Kopf", 0, -4, 300, 16)
    c.setFont("Helvetica-Bold", 12); c.setFillColorRGB(0.6, 0.1, 0.1); c.drawString(0, 0, "Text in einem Formularobjekt")
    c.endForm()
    c.saveState(); c.translate(56, 630); c.doForm("Kopf"); c.restoreState()
    # 5. A justified paragraph (word spacing, Tw).
    style = ParagraphStyle("j", fontName="Times-Roman", fontSize=11, leading=14, alignment=TA_JUSTIFY)
    Frame(56, 470, 300, 140, showBoundary=0).addFromList([Paragraph(P3 + " " + P5, style)], c)
    # 6. Table-like rows: label and value far apart on the same line.
    c.setFont("Helvetica", 10); c.setFillColorRGB(0, 0, 0)
    for i, (k, v) in enumerate([("Rechnungsnummer", "2024-0815"), ("Kundennummer", "K-4711")]):
        c.drawString(56, 430 - i * 16, k); c.drawString(400, 430 - i * 16, v)
    c.showPage()
    # 7. A landscape page turned 90 degrees, so it is shown upright as portrait and its text runs down the screen.
    c.setPageSize((H, W))
    c.setPageRotation(90)
    c.setFont("Helvetica", 12)
    c.drawString(56, 500, "Diese Seite ist um neunzig Grad gedreht.")
    c.drawString(56, 484, "Der Text muss trotzdem gefunden werden.")
    c.showPage()
    c.save()


# Optional names after the folder make only those files: chrome, writer, tricky.
which = set(sys.argv[2:]) or {"chrome", "writer", "tricky"}
if "chrome" in which:
    chrome_pdf(os.path.join(out, "text_chrome.pdf"))
if "writer" in which:
    writer_pdf(os.path.join(out, "text_writer.pdf"))
if "tricky" in which:
    tricky_pdf(os.path.join(out, "text_tricky.pdf"))
print("written to", out)
