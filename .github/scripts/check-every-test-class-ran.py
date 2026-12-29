"""Fails unless each test class has a report in target/surefire-reports (W-869): the tiers run in parts, and a class left out of
every part, or lost with a part that broke off, must not pass as green. Benchmarks and abstract base classes do not run here."""
import pathlib
import re
import sys

tests = pathlib.Path("src/test/java")
missing = []
expected = 0
for source in sorted(tests.rglob("*Test.java")):
    text = source.read_text(encoding="utf-8")
    if '@Tag("benchmark")' in text or re.search(rf"^(public )?abstract class {source.stem}\b", text, re.MULTILINE):
        continue
    expected += 1
    name = ".".join(source.relative_to(tests).with_suffix("").parts)
    if not pathlib.Path(f"target/surefire-reports/TEST-{name}.xml").exists():
        missing.append(name)

print(f"{expected - len(missing)} of {expected} test classes ran.")
if missing:
    print(f"::error title=Test classes that did not run::{', '.join(missing)}")
sys.exit(1 if missing or not expected else 0)
