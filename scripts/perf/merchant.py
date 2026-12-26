"""Read-only HTTP benchmark on a disposable, seeded MySQL/Redis stack."""
import argparse
from decimal import Decimal, ROUND_HALF_UP
import importlib.util
import json
import math
import re
import statistics
import tempfile
import time
from pathlib import Path

spec = importlib.util.spec_from_file_location("stack", Path(__file__).resolve().parents[1] / "docker-e2e.py")
stack = importlib.util.module_from_spec(spec)
spec.loader.exec_module(stack)

CASES = {
    "trend365": "stat/order-trend?days=365",
    "trend7": "stat/order-trend?days=7",
    "customers100": "customer/page?page=1&size=100",
    "customers20": "customer/page?page=1&size=20",
    "dashboard": "stat/dashboard",
    "status": "stat/order-status",
    "kpi": "stat/analysis/kpi?days=7",
    "revenue": "stat/analysis/revenue-trend?months=6",
    "segments": "stat/analysis/customer-segments",
    "heatmap": "stat/analysis/hourly-heatmap",
}
# No real client records. Stable ordering, mixed states and repeat buyers.
SEED = """
CREATE TABLE digits (d INT);
INSERT INTO digits VALUES (0),(1),(2),(3),(4),(5),(6),(7),(8),(9);
CREATE TABLE nums AS SELECT a.d+10*b.d+100*c.d+1000*f.d+10000*g.d AS n
 FROM digits a CROSS JOIN digits b CROSS JOIN digits c CROSS JOIN digits f CROSS JOIN digits g;
INSERT INTO user(id,nickname,register_time)
 SELECT n+1,CONCAT('Customer ',n),DATE_SUB(CURRENT_DATE,INTERVAL n HOUR) FROM nums WHERE n<2000;
INSERT INTO `order`(order_no,user_id,status,pay_status,delivery_type,goods_amount,pay_amount,created_at)
 SELECT CONCAT('BENCH',n),1+MOD(n,1900),CASE MOD(n,10) WHEN 0 THEN 6 WHEN 1 THEN 8 WHEN 2 THEN 1 ELSE 5 END,
 CASE MOD(n,10) WHEN 0 THEN 0 WHEN 1 THEN 2 ELSE 1 END,2,25.25,23.15,
 DATE_ADD(DATE_SUB(CURRENT_DATE,INTERVAL MOD(n,95) DAY),INTERVAL MOD(n,24) HOUR)
 FROM nums WHERE n<40000;
DROP TABLE nums;
""" + "DROP TABLE digits;"

def validate_periods(results):
    # Independent oracle from the deterministic fixture, including both window boundaries.
    from collections import Counter
    rows = range(40000)
    paid = [n for n in rows if n % 10 >= 2]
    week = [n for n in paid if n % 95 < 7]
    kpi = results['kpi']['response']
    assert kpi['orderCount'] == len(week)
    assert Decimal(kpi['totalRevenue']) == Decimal('23.15') * len(week)
    assert Decimal(kpi['avgPrice']) == Decimal('23.15')
    assert Decimal(kpi['conversionRate']) == (Decimal(100 * len(week)) /
        sum(n % 95 < 7 for n in rows)).quantize(Decimal('0.1'), rounding=ROUND_HALF_UP)
    hours = Counter(n % 24 for n in rows if n % 95 < 30)
    assert results['heatmap']['response'] == [{'hour':h,'count':hours[h]} for h in range(24)]
    customers = Counter(n % 1900 for n in paid)
    active = {n % 1900 for n in paid if n % 95 < 30}
    spend = [customers[user] * Decimal('23.15') for user in active]
    counts = [sum(v >= 1000 for v in spend), sum(300 <= v < 1000 for v in spend),
              sum(v < 300 for v in spend), len(customers) - len(active)]
    summary = results['segments']['response']
    assert [s['count'] for s in summary['segments']] == counts
    assert Decimal(summary['avgLtv']) == (Decimal('23.15') * len(paid) /
        len(customers)).quantize(Decimal('.01'), rounding=ROUND_HALF_UP)
    print('Validated KPI, hourly counts, buyer cohorts and LTV against 40,000 fixture rows')

def run(output, reference, legacy=False):
    with tempfile.TemporaryDirectory(prefix=stack.PROJECT) as tmp:
        folder = stack.folder = Path(tmp)
        schema = (stack.ROOT / "database/schema.sql").read_text(encoding="utf8")
        tables = re.findall(r'^CREATE TABLE .*?^\) ENGINE=.*?;$', schema, re.M | re.S)
        if len(tables) < 36 or any("INSERT INTO" in t for t in tables):
            raise ValueError("Unexpected schema")
        (folder / "init.sql").write_text("SET NAMES utf8mb4;\n" + "\n".join(tables) + SEED, encoding="utf8")
        (folder / "compose.yaml").write_text(stack.CONFIG, encoding="utf8")
        (folder / "sink.js").write_text(stack.SINK, encoding="utf8")
        try:
            stack.compose("up", "-d", "--wait", "--wait-timeout", "170", "--pull", "never")
            stack.base = "http://" + stack.compose("port", "app", "8080")
            if not stack.base.startswith("http://127.0.0.1:"):
                raise RuntimeError("Expected isolated stack")
            if stack.sql("SELECT count(*) FROM `order`") != "40000":
                raise RuntimeError("Incomplete fixture")
            stack.redis("SET", "captcha:bench", "4827", "EX", "60")
            token = stack.api("pub/admin/login", {"username":"admin","password":stack.PASSWORD,
                              "captchaKey":"bench","captchaCode":"4827"})["token"]
            results = {"image":stack.ENV["TEST_IMAGE"], "date":stack.sql("SELECT CURRENT_DATE"),
                       "orders":40000, "users":2000, "warmup":3, "samples":20, "results":{}}
            for name, path in CASES.items():
                elapsed = []
                for i in range(23):
                    start = time.perf_counter()
                    data = stack.api("admin/" + path, token=token)
                    duration = (time.perf_counter() - start) * 1000
                    if i == 0:
                        expected = data
                    if data != expected or not data:
                        raise ValueError(f"{name} inconsistent results")
                    if i >= 3:
                        elapsed.append(round(duration,3))
                    # Keep below the application's admin rate limit.
                    time.sleep(max(0, 0.06 - duration / 1000))
                result = {"path":path, "ms":elapsed, "median":round(statistics.median(elapsed),3),
                          "p95":sorted(elapsed)[math.ceil(.95 * len(elapsed))-1], "response":data}
                results["results"][name] = result
                print(name, result["median"], result["p95"], flush=True)
            if not legacy:
                validate_periods(results["results"])
            output.write_text(json.dumps(results, default=str, ensure_ascii=False, indent=2),encoding="utf8")
            if reference:
                old = json.loads(reference.read_text(encoding="utf8"))
                new = json.loads(output.read_text(encoding="utf8"))
                for name, row in new["results"].items():
                    if name in {"segments","kpi","heatmap"}:
                        continue  # corrected date ranges and cohorts validated above
                    if old["results"][name]["response"] != row["response"]:
                        raise ValueError(f"{name} differs from reference")
                print("All seven unchanged contracts match the reference")
        finally:
            stack.compose("down", "--volumes", "--timeout", "12")

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--reference", type=Path)
    parser.add_argument("--legacy-677bea0", action="store_true",
                        help="Capture the original 8-day KPI and overlapping cohorts on the baseline image only")
    args = parser.parse_args()
    if args.legacy_677bea0 and (args.reference or stack.ENV["TEST_IMAGE"] != "xianguoji-server:before-677bea0"):
        parser.error("legacy capture requires the original baseline image and no --reference")
    if args.output.exists():
        parser.error("Choose a new output path to preserve previous measurements")
    args.output.parent.mkdir(parents=True,exist_ok=True)
    run(args.output, args.reference, args.legacy_677bea0)
