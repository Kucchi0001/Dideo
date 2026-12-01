import sys
from pathlib import Path

try:
    import yaml
except ImportError:
    print("  PyYAML 未安装，跳过严格解析")
    sys.exit(0)

path = Path(sys.argv[1])
with path.open(encoding="utf-8") as fh:
    doc = yaml.safe_load(fh)

# YAML 1.1 会把裸 on: 解析成 True，GitHub 用 1.2。这里只取 jobs 做结构检查。
jobs = doc.get("jobs", {})
print(f"  jobs: {len(jobs)}")
for name, job in jobs.items():
    steps = job.get("steps", [])
    runner = job.get("runs-on")
    cond = job.get("if")
    print(f"    {name:10} {len(steps):2} steps  runs-on={runner}" + (f"  if={cond}" if cond else ""))

# 检查每个 job 的步骤都有 name 或 uses
problems = []
for name, job in jobs.items():
    for i, step in enumerate(job.get("steps", [])):
        if not step.get("name") and not step.get("uses"):
            problems.append(f"{name} 的第 {i + 1} 步既没有 name 也没有 uses")

if problems:
    for p in problems:
        print(f"  XX {p}")
    sys.exit(1)

print("  YAML 解析通过，所有步骤都有标识")
