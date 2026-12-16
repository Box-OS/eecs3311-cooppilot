"""Builds stage3-report.pdf (repository root) from docs/stage3/stage3-report.md with pandoc and headless Chrome/Edge.

Run from anywhere: python docs/stage3/build_report.py
"""
import os
import re
import shutil
import subprocess

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
SRC = os.path.join(ROOT, "docs", "stage3", "stage3-report.md")
CHROMES = [r"C:\Program Files\Google\Chrome\Application\chrome.exe",
           r"C:\Program Files (x86)\Google\Chrome\Application\chrome.exe",
           r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe", "google-chrome", "chromium"]
CSS = """
@page { size: Letter; margin: 16mm 14mm; }
body { font-family: 'Segoe UI', Arial, sans-serif; font-size: 10pt; line-height: 1.42; color: #1d2433; margin: 0 4px; max-width: none; }
h1 { font-size: 16pt; border-bottom: 2px solid #1d2433; padding-bottom: 3px; margin-top: 24px; page-break-after: avoid; }
h2 { font-size: 12.5pt; margin-top: 16px; page-break-after: avoid; }
h3 { font-size: 11pt; margin-top: 14px; page-break-after: avoid; }
header h1.title { border: none; font-size: 21pt; margin-bottom: 2px; }
header p.subtitle { font-size: 12pt; margin: 0; color: #344054; }
header p.author { color: #667085; margin-top: 4px; }
table { border-collapse: collapse; width: 100%; margin: 8px 0 12px; font-size: 8.4pt; }
tr { page-break-inside: avoid; }
th, td { border: 1px solid #d0d5dd; padding: 3px 5px; vertical-align: top; text-align: left; }
th { background: #f2f4f7; }
code { font-family: Consolas, monospace; font-size: 8.4pt; background: #f2f4f7; padding: 0 2px; word-break: break-all; }
pre { background: #f6f8fa; padding: 6px 8px; font-size: 8.2pt; white-space: pre-wrap; }
pre code { background: none; word-break: normal; }
img { max-width: 100%; border: 1px solid #e4e7ec; margin: 6px 0; page-break-inside: avoid; }
nav#TOC { font-size: 9.5pt; } nav#TOC ul { list-style: none; padding-left: 14px; }
"""


def main():
    text = open(SRC, encoding="utf-8").read()
    # images are relative to docs/stage3; the HTML is written to target/
    text = re.sub(r"!\[([^\]]*)\]\((screenshots/[^)]+)\)",
                  lambda m: f"![{m.group(1)}]({os.path.join(ROOT, 'docs', 'stage3', m.group(2)).replace(os.sep, '/')})", text)
    os.makedirs(os.path.join(ROOT, "target"), exist_ok=True)
    tmp = os.path.join(ROOT, "target", "stage3-report.tmp.md")
    open(tmp, "w", encoding="utf-8").write(text)
    css = os.path.join(ROOT, "target", "report3.css")
    open(css, "w", encoding="utf-8").write(CSS)
    html = os.path.join(ROOT, "target", "stage3-report.html")
    subprocess.run(["pandoc", "-f", "markdown-tex_math_dollars", tmp, "-s", "--toc", "--toc-depth=2", "-c", css,
                    "--metadata", "lang=en", "-o", html], check=True)
    pdf = os.path.join(ROOT, "stage3-report.pdf")
    browser = next((b for b in CHROMES if os.path.exists(b) or shutil.which(b)), None)
    if browser is None:
        raise SystemExit("No Chrome/Edge found: open target/stage3-report.html and print it to PDF")
    subprocess.run([browser, "--headless=new", "--disable-gpu", "--no-pdf-header-footer",
                    "--allow-file-access-from-files", "--print-to-pdf=" + pdf, "file:///" + html.replace(os.sep, "/")],
                   check=False, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    print("wrote", pdf, os.path.getsize(pdf), "bytes")


if __name__ == "__main__":
    main()
