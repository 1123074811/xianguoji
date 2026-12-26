"""Measure JS/CSS response bodies on the two local review sites with a fresh browser."""
import json
import sys
from pathlib import Path
from playwright.sync_api import sync_playwright

def measure(browser, name, port, output):
    page = browser.new_page(viewport={"width":393,"height":852} if name=="user" else {"width":1440,"height":900})
    base = f"http://127.0.0.1:{port}"
    url = base + ("/#/pagesA/goods-detail/index?id=20" if name=="user" else "/login")
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    data = {}
    for step in ["cold","repeat"]:
        page.goto(url, wait_until="domcontentloaded")
        if name=="user":
            page.locator(".goods-title").first.wait_for(timeout=15000)
            page.wait_for_function("document.querySelector('.slide-image img')?.naturalWidth>0",timeout=20000)
        else:
            page.locator("input").first.wait_for(timeout=15000)
        page.wait_for_load_state("networkidle",timeout=25000)
        rows = page.evaluate("""() => performance.getEntriesByType('resource')
            .filter(r=>r.name.startsWith(location.origin+'/assets/') && /\\.(css|js)$/.test(r.name))
            .map(r=>({file:new URL(r.name).pathname,wire:r.transferSize,encoded:r.encodedBodySize,raw:r.decodedBodySize}))""")
        assert rows and not errors, errors
        data[step] = {"bytes":sum(row["wire"] for row in rows), "assets":rows}
        data[step]["fontBytes"] = page.evaluate("""() => performance.getEntriesByType('resource')
            .filter(r => r.initiatorType === 'css' && r.name.includes('.woff'))
            .reduce((sum, r) => sum + r.transferSize, 0)""")
        print(name,step,len(rows),data[step]["bytes"],flush=True)
        if step == "cold":
            page.screenshot(path=output / f"{name}-{sys.argv[1]}.png")
        page.goto("about:blank")
    page.close()
    return data

with sync_playwright() as pw:
    browser = pw.chromium.launch()
    output = Path("docs/evidence") / sys.argv[1]
    if (output / f"assets-{sys.argv[1]}.json").exists():
        raise FileExistsError("Use a new evidence directory")
    output.mkdir(parents=True,exist_ok=True)
    report = {site:measure(browser,site,port,output) for site,port in [("user",5173),("merchant",5174)]}
    (output / f"assets-{sys.argv[1]}.json").write_text(json.dumps(report,indent=2),encoding="utf8")
    browser.close()
