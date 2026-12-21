"""Generate the sample documents used by the instrumentation tests.

Usage:
    pip install reportlab pypdf python-docx openpyxl python-pptx
    (optional) LibreOffice, to also produce the legacy .doc/.xls/.ppt samples
    python scripts/make_test_docs.py app/src/androidTest/assets
"""
import glob
import os
import sys

from reportlab.lib.pagesizes import A4
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen import canvas

out = sys.argv[1] if len(sys.argv) > 1 else "."
os.makedirs(out, exist_ok=True)

font = "Helvetica"
for p in glob.glob("/usr/share/fonts/**/DejaVuSans.ttf", recursive=True):
    pdfmetrics.registerFont(TTFont("DejaVu", p))
    font = "DejaVu"
    break

# 5-page report with an outline
report = os.path.join(out, "Annual_Report.pdf")
c = canvas.Canvas(report, pagesize=A4)
for i in range(1, 6):
    c.setFont(font, 22)
    c.drawString(72, 770, f"Chapter {i}: Annual Report")
    c.bookmarkPage(f"p{i}")
    c.addOutlineEntry(f"Chapter {i}", f"p{i}", level=0)
    c.setFont(font, 12)
    y = 730
    for j in range(25):
        c.drawString(72, y, f"Line {j + 1}: The company delivered strong growth this quarter. Revenue rose {10 + j}%.")
        y -= 22
    c.showPage()
c.save()

# Password-protected copy (password: 1234)
from pypdf import PdfReader, PdfWriter

w = PdfWriter()
w.append(PdfReader(report))
w.encrypt("1234")
w.write(os.path.join(out, "Protected_1234.pdf"))

# Fillable form
c = canvas.Canvas(os.path.join(out, "Application_Form.pdf"), pagesize=A4)
c.setFont("Helvetica", 14)
c.drawString(72, 780, "Application form")
f = c.acroForm
c.drawString(72, 730, "Name:"); f.textfield(name="name", x=160, y=720, width=300, height=22)
c.drawString(72, 690, "City:"); f.textfield(name="city", x=160, y=680, width=300, height=22)
c.drawString(72, 650, "Agree:"); f.checkbox(name="agree", x=160, y=645, size=18)
c.drawString(72, 610, "Plan:"); f.choice(name="plan", x=160, y=600, width=150, height=22, options=["Basic", "Pro", "Team"], value="Basic")
c.save()

# Word document: formatting, lists, table with merged cells, image, page break, non-ASCII text
from docx import Document
from docx.enum.text import WD_COLOR_INDEX, WD_ALIGN_PARAGRAPH
from docx.shared import Pt, RGBColor, Inches
from docx.oxml.ns import qn
from docx.oxml import OxmlElement

png = os.path.join(out, "_chart.png")
import struct, zlib
def write_png(path, w=120, h=80):
    rows = b"".join(b"\x00" + b"".join(bytes((229, 56, 59) if (x // 20 + y // 20) % 2 else (43, 108, 217)) for x in range(w)) for y in range(h))
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    with open(path, "wb") as fh:
        fh.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))
write_png(png)

d = Document()
d.add_heading("Meeting Notes", 0)
p = d.add_paragraph("This document contains ")
p.add_run("bold").bold = True
p.add_run(" and ")
p.add_run("italic").italic = True
p.add_run(" text, ")
r = p.add_run("red text"); r.font.color.rgb = RGBColor(0xC0, 0x00, 0x00)
p.add_run(", ")
r = p.add_run("highlighted"); r.font.highlight_color = WD_COLOR_INDEX.YELLOW
p.add_run(" and ")
r = p.add_run("large"); r.font.size = Pt(18)
p.add_run(" words. Unicode: café, naïve, Zürich, Ålesund.")
d.add_heading("Agenda", level=1)
for x in ["Budget", "Timeline", "Risks"]:
    d.add_paragraph(x, style="List Bullet")
d.add_heading("Steps", level=2)
for x in ["Collect feedback", "Draft the plan", "Review with the team"]:
    d.add_paragraph(x, style="List Number")
c = d.add_paragraph("Centered closing line"); c.alignment = WD_ALIGN_PARAGRAPH.CENTER
t = d.add_table(rows=3, cols=3); t.style = "Table Grid"
for r_ in range(3):
    for col in range(3):
        t.cell(r_, col).text = f"H{r_}{col}"
m = t.cell(0, 0).merge(t.cell(0, 1)); m.text = "Merged header"
d.add_picture(png, width=Inches(1.5))
d.add_page_break()
d.add_paragraph("Second page content.")
d.save(os.path.join(out, "Meeting_Notes.docx"))

# Excel workbook: number formats, dates, bold header with fill, merged title, two sheets
from openpyxl import Workbook
from openpyxl.styles import Font, PatternFill, Alignment
import datetime

wb = Workbook()
ws = wb.active
ws.title = "Sales"
ws["A1"] = "Quarterly sales"; ws.merge_cells("A1:D1"); ws["A1"].font = Font(bold=True, size=14); ws["A1"].alignment = Alignment(horizontal="center")
ws.append(["Month", "Revenue", "Growth", "Date"])
for c in ws[2]:
    c.font = Font(bold=True, color="FFFFFF"); c.fill = PatternFill("solid", fgColor="E5383B")
for i, m in enumerate(["January", "February", "March", "April"]):
    ws.append([m, 1000 + i * 120.5, 0.05 + i * 0.01, datetime.date(2026, i + 1, 15)])
    ws.cell(ws.max_row, 2).number_format = '"$"#,##0.00'
    ws.cell(ws.max_row, 3).number_format = "0.0%"
    ws.cell(ws.max_row, 4).number_format = "yyyy-mm-dd"
ws.column_dimensions["A"].width = 14
ws2 = wb.create_sheet("Summary")
ws2["A1"] = "Total"
ws2["B1"] = 5720
wb.save(os.path.join(out, "Budget.xlsx"))

# PowerPoint deck: title slide, bullets, filled shape, picture, table
from pptx import Presentation
from pptx.util import Inches as PI, Pt as PPt
from pptx.dml.color import RGBColor as PRGB
from pptx.enum.shapes import MSO_SHAPE

pr = Presentation()
s = pr.slides.add_slide(pr.slide_layouts[0]); s.shapes.title.text = "Product Launch"; s.placeholders[1].text = "2026 plan"
s = pr.slides.add_slide(pr.slide_layouts[1]); s.shapes.title.text = "Goals"; s.placeholders[1].text = "Market share\nNew countries"
s = pr.slides.add_slide(pr.slide_layouts[5]); s.shapes.title.text = "Results"
box = s.shapes.add_shape(MSO_SHAPE.RECTANGLE, PI(0.5), PI(1.8), PI(3), PI(1.2))
box.fill.solid(); box.fill.fore_color.rgb = PRGB(0x2B, 0x6C, 0xD9); box.text_frame.text = "Revenue +19%"
box.text_frame.paragraphs[0].runs[0].font.size = PPt(24); box.text_frame.paragraphs[0].runs[0].font.color.rgb = PRGB(0xFF, 0xFF, 0xFF)
s.shapes.add_picture(png, PI(4.2), PI(1.8), width=PI(2.4))
tb = s.shapes.add_table(3, 2, PI(0.5), PI(3.6), PI(6), PI(1.5)).table
for i, (a_, b_) in enumerate([("Quarter", "Revenue"), ("Q3", "$1.6M"), ("Q4", "$1.9M")]):
    tb.cell(i, 0).text = a_; tb.cell(i, 1).text = b_
pr.save(os.path.join(out, "Product_Launch.pptx"))
os.remove(png)

# Legacy binary versions (.doc, .xls, .ppt) and a PDF export, converted with LibreOffice when it is installed.
import shutil, subprocess, tempfile
soffice = shutil.which("soffice") or shutil.which("libreoffice")
if soffice:
    with tempfile.TemporaryDirectory() as profile:
        # Meeting_Notes.pdf is a Word-style PDF used by the PDF to Word test.
        for src, fmt in [("Meeting_Notes.docx", "doc:MS Word 97"), ("Budget.xlsx", "xls:MS Excel 97"), ("Product_Launch.pptx", "ppt:MS PowerPoint 97"),
                         ("Meeting_Notes.docx", "pdf")]:
            subprocess.run([soffice, f"-env:UserInstallation=file://{profile}", "--headless", "--convert-to", fmt,
                            "--outdir", out, os.path.join(out, src)], check=True, capture_output=True)
else:
    print("LibreOffice not found: skipping .doc/.xls/.ppt samples")

with open(os.path.join(out, "notes.txt"), "w", encoding="utf-8") as fh:
    fh.write("Hello world!\nThis is a plain text file.\n")

print("Sample documents written to", out)
