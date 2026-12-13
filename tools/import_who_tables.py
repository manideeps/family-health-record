#!/usr/bin/env python3
"""Import WHO's published LMS spreadsheets into auditable CSV assets using only stdlib.

Default mode is pinned: it reads app/src/main/assets/who/sources.json, downloads each
source .xlsx into reference-source/ when it is not already there, checks its SHA-256
against sources.json, and regenerates the CSV next to the manifest.

    python tools/import_who_tables.py             # pinned, verified rebuild
    python tools/import_who_tables.py --discover  # re-scrape WHO's pages and rewrite sources.json

The WHO tables are (c) World Health Organization and are not covered by this project's
Apache-2.0 licence; see NOTICE.
"""
import csv
import hashlib
import io
import json
from pathlib import Path
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
SOURCES = ROOT / 'reference-source'
ASSETS = ROOT / 'app/src/main/assets/who'
MANIFEST = ASSETS / 'sources.json'
PAGES = ['weight-for-age', 'length-height-for-age', 'head-circumference-for-age', 'weight-for-length-height', 'body-mass-index-for-age-bmi-for-age']
NS = {'s': 'http://schemas.openxmlformats.org/spreadsheetml/2006/main'}

def fetch(url):
    request = urllib.request.Request(url, headers={'User-Agent': 'family-health-record-import/1.0'})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read()

def workbook_rows(data):
    with zipfile.ZipFile(io.BytesIO(data)) as book:
        strings = [''.join(x.itertext()) for x in ET.fromstring(book.read('xl/sharedStrings.xml')).findall('s:si', NS)] if 'xl/sharedStrings.xml' in book.namelist() else []
        sheet = ET.fromstring(book.read('xl/worksheets/sheet1.xml'))
        rows = []
        for row in sheet.findall('.//s:row', NS):
            values = []
            for cell in row:
                value = cell.findtext('s:v', default='', namespaces=NS)
                values.append(strings[int(value)] if cell.attrib.get('t') == 's' else value)
            rows.append(values)
        return rows

def write_csv(name, rows):
    """Write one asset CSV from parsed workbook rows; returns the header row, or None if skipped."""
    header = rows[0]
    if header[1:4] != ['L', 'M', 'S']:
        print('SKIPPED unexpected header', name, header)
        return None
    asset = ASSETS / name.replace('.xlsx', '.csv')
    with asset.open('w', newline='') as output:
        writer = csv.writer(output)
        writer.writerow(['x', 'l', 'm', 's', 'sd_minus2', 'sd0', 'sd_plus2'])
        for row in rows[1:]:
            if len(row) < 4 or not row[0]: continue
            writer.writerow(row[:4] + [row[header.index('SD2neg')], row[header.index('SD0')], row[header.index('SD2')]])
    return header

def pinned():
    """Rebuild every CSV from the sources listed in sources.json, downloading and verifying as needed."""
    SOURCES.mkdir(exist_ok=True)
    for entry in json.loads(MANIFEST.read_text()):
        name = entry['asset'].replace('.csv', '.xlsx')
        path = SOURCES / name
        if path.exists():
            data = path.read_bytes()
        else:
            print('downloading', name, flush=True)
            data = fetch(entry['source_url'])
            path.write_bytes(data)
        digest = hashlib.sha256(data).hexdigest()
        if digest != entry['source_sha256']:
            path.unlink()  # do not keep a file that failed verification
            sys.exit(f"SHA-256 mismatch for {name}: expected {entry['source_sha256']}, got {digest}. WHO may have republished the table; re-run with --discover and review the diff.")
        rows = workbook_rows(data)
        if write_csv(name, rows):
            print(name, len(rows) - 1, 'verified', flush=True)

def discover():
    """Scrape WHO's pages for the expanded z-score tables and rewrite sources.json."""
    SOURCES.mkdir(exist_ok=True)
    manifest = []
    for indicator in PAGES:
        page_url = 'https://www.who.int/' + ('toolkits' if indicator.startswith('body-mass') else 'tools') + '/child-growth-standards/standards/' + indicator
        html = fetch(page_url).decode()
        urls = sorted(set(re.findall(r'https://cdn\.who\.int/[^"<>\s]+\.xlsx(?:\?[^"<>\s]*)?', html)))
        urls = [u.replace('&amp;', '&') for u in urls if 'expanded' in u and ('zscore' in u or '-z-' in u)]
        for url in urls:
            name = url.split('/')[-1].split('?')[0].replace('-zscore-expanded-tables', '').replace('-z-expanded-tables', '').replace('-zscore-expanded-table', '')
            data = fetch(url)
            (SOURCES / name).write_bytes(data)
            rows = workbook_rows(data)
            header = write_csv(name, rows)
            if header is None: continue
            manifest.append({'asset': name.replace('.xlsx', '.csv'), 'source_url': url, 'page_url': page_url, 'source_sha256': hashlib.sha256(data).hexdigest(), 'rows': len(rows)-1, 'coordinate': header[0], 'retrieved': '2026-09-16'})
            print(name, len(rows)-1, header[0], flush=True)
    MANIFEST.write_text(json.dumps(manifest, indent=2) + '\n')

def main():
    ASSETS.mkdir(parents=True, exist_ok=True)
    if '--discover' in sys.argv[1:]:
        discover()
    else:
        pinned()

if __name__ == '__main__': main()
