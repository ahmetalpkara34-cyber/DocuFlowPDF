"""Generate the sample documents used by the instrumentation tests.

Usage:
    pip install reportlab pypdf python-docx openpyxl python-pptx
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

# Word document: formatting, list, table, page break, non-ASCII text
from docx import Document

d = Document()
d.add_heading("Meeting Notes", 0)
p = d.add_paragraph("This document contains ")
p.add_run("bold").bold = True
p.add_run(" and ")
p.add_run("italic").italic = True
p.add_run(" text. Unicode: café, naïve, Zürich, Ålesund.")
d.add_heading("Agenda", level=1)
for x in ["Budget", "Timeline", "Risks"]:
    d.add_paragraph(x, style="List Bullet")
t = d.add_table(rows=3, cols=3)
for r in range(3):
    for col in range(3):
        t.cell(r, col).text = f"H{r}{col}"
d.add_page_break()
d.add_paragraph("Second page content.")
d.save(os.path.join(out, "Meeting_Notes.docx"))

# Excel workbook with two sheets
from openpyxl import Workbook

wb = Workbook()
ws = wb.active
ws.title = "Sales"
ws.append(["Month", "Revenue", "Costs"])
for i, m in enumerate(["January", "February", "March", "April"]):
    ws.append([m, 1000 + i * 120, 600 + i * 50])
ws2 = wb.create_sheet("Summary")
ws2["A1"] = "Total"
ws2["B1"] = 5720
wb.save(os.path.join(out, "Budget.xlsx"))

# PowerPoint deck
from pptx import Presentation

pr = Presentation()
s = pr.slides.add_slide(pr.slide_layouts[0]); s.shapes.title.text = "Product Launch"; s.placeholders[1].text = "2026 plan"
s = pr.slides.add_slide(pr.slide_layouts[1]); s.shapes.title.text = "Goals"; s.placeholders[1].text = "Market share\nNew countries"
pr.save(os.path.join(out, "Product_Launch.pptx"))

with open(os.path.join(out, "notes.txt"), "w", encoding="utf-8") as fh:
    fh.write("Hello world!\nThis is a plain text file.\n")

print("Sample documents written to", out)
