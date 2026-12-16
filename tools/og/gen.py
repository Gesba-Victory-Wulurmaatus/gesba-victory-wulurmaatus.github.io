"""Buat halaman undangan bernama (u/<slug>/) + gambar pratinjau WA.
Dipakai manual (python3 tools/og/gen.py "Nama") atau otomatis oleh GitHub Actions
(membaca nama tambahan dari halaman Kirim Undangan lewat Cloudinary)."""
import asyncio, json, os, re, subprocess, sys, time, unicodedata, urllib.parse, urllib.request
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
HERE = os.path.dirname(os.path.abspath(__file__))
LIST = os.path.join(ROOT, 'u', 'list.json')
SITE = 'https://gesba-victory-wulurmaatus.github.io'

def slugify(n):
    s = unicodedata.normalize('NFKD', n.replace('‑', '-')).encode('ascii', 'ignore').decode().lower()
    return re.sub(r'-+', '-', re.sub(r'[^a-z0-9]+', '-', s)).strip('-')[:60] or 'tamu'

def hash_of(n):
    s = re.sub(r'\s+', '-', n.strip().replace('-', '‑'))
    return urllib.parse.quote(s, safe=".~_!*'()-")

def page(n, slug):
    h = hash_of(n); esc = n.replace('&', '&amp;').replace('"', '&quot;').replace('<', '&lt;')
    dot = '' if n.rstrip().endswith('.') else '.'
    return f'''<!DOCTYPE html><html lang="id"><head><meta charset="utf-8">
<title>Undangan untuk {esc}</title>
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta property="og:type" content="website">
<meta property="og:title" content="Undangan Ibadah Perayaan Pra-Natal GESBA Victory Wulurmaatus">
<meta property="og:description" content="Kepada Yth. {esc}{dot} Minggu, 20 Desember 2026 pukul 15.00 WITA.">
<meta property="og:image" content="{SITE}/u/{slug}/og2.jpg">
<meta property="og:image:width" content="1800"><meta property="og:image:height" content="945">
<meta property="og:url" content="{SITE}/u/{slug}/">
<meta name="twitter:card" content="summary_large_image">
<meta name="theme-color" content="#0a0704">
<meta http-equiv="refresh" content="0;url=../../#{h}">
<style>html,body{{margin:0;height:100%;background:#0a0704}}</style>
<script>location.replace("../../#{h}")</script>
</head><body></body></html>'''

def load_list():
    try: return json.load(open(LIST, encoding='utf-8'))
    except Exception: return []

async def render(items):
    from playwright.async_api import async_playwright
    port = 8899
    srv = subprocess.Popen([sys.executable, '-m', 'http.server', str(port)], cwd=HERE, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); time.sleep(1)
    try:
        async with async_playwright() as p:
            b = await p.chromium.launch(); pg = await b.new_page(viewport={'width': 1200, 'height': 630}, device_scale_factor=1.5)
            await pg.goto(f'http://localhost:{port}/og.html'); await pg.wait_for_timeout(500)
            for n, slug in items:
                d = os.path.join(ROOT, 'u', slug); os.makedirs(d, exist_ok=True)
                await pg.evaluate(f"setName({json.dumps(n.replace('-', chr(0x2011)))})")
                await pg.locator('#C').screenshot(path=os.path.join(d, 'og2.jpg'), type='jpeg', quality=86)
                open(os.path.join(d, 'index.html'), 'w', encoding='utf-8').write(page(n, slug))
            await b.close()
    finally: srv.terminate()

def cloud_added():
    """Nama tambahan dari halaman Kirim Undangan (catatan di Cloudinary, tag kirimundangan)."""
    url = f'https://res.cloudinary.com/wt3ae22b/image/list/kirimundangan.json?_={int(time.time())}'
    try: j = json.load(urllib.request.urlopen(url, timeout=30))
    except Exception as e: print('cloudinary:', e); return []
    ev = []
    for r in j.get('resources', []):
        c = (r.get('context') or {}).get('custom') or {}
        if c.get('n') and c.get('a'): ev.append((int(c.get('t') or 0), c['a'], c['n']))
    ex = {}
    for t, a, n in sorted(ev):
        if a == 'add': ex[n] = t
        elif a == 'del': ex.pop(n, None)
    return list(ex)

def main(names):
    L = load_list(); have = {x['n'] for x in L}; slugs = {x['slug'] for x in L}
    todo = []
    for n in names:
        n = re.sub(r'\s+', ' ', n.replace('‑', '-')).strip()
        if not n or n in have: continue
        s = slugify(n); base = s; k = 2
        while s in slugs or (os.path.exists(os.path.join(ROOT, 'u', s)) and s not in slugs): s = f'{base}-{k}'; k += 1
        todo.append((n, s)); slugs.add(s); have.add(n)
    if not todo: print('tidak ada nama baru'); return 0
    asyncio.run(render(todo))
    L += [{'n': n, 'slug': s} for n, s in todo]
    json.dump(L, open(LIST, 'w', encoding='utf-8'), ensure_ascii=False, indent=0)
    for n, s in todo: print('dibuat:', n, '->', f'{SITE}/u/{s}/')
    return len(todo)

if __name__ == '__main__':
    args = sys.argv[1:]
    main(cloud_added() if args == ['--cloud'] else args)
