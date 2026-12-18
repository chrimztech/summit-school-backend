"""Seed a fresh Summit School Hub DB with demo data and one login per role, via the API.

Usage: python scripts/seed_demo_accounts.py [http://localhost:8091/api]
Idempotent: safe to re-run. Staff/parent logins are created with must-change-password set;
clear it for local testing with:
  UPDATE app_users SET must_change_password=false WHERE email LIKE '%@summit.test';
"""
import json, os, sys, urllib.request, urllib.error

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8091/api"
PW = "Summit@2026"
TOKEN = None


def call(method, path, body=None, token=None, ok=(200, 201, 204)):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    t = token or TOKEN
    if t:
        req.add_header("Authorization", "Bearer " + t)
    try:
        with urllib.request.urlopen(req) as r:
            txt = r.read().decode()
            return r.status, (json.loads(txt) if txt else None)
    except urllib.error.HTTPError as e:
        txt = e.read().decode()
        try:
            j = json.loads(txt)
        except Exception:
            j = txt
        if e.code not in ok:
            print(f"  !! {method} {path} -> {e.code}: {str(j)[:300]}")
        return e.code, j


def login(email, pw):
    s, r = call("POST", "/auth/login", {"identifier": email, "password": pw}, token="")
    return r if s == 200 else None


admin = login("admin@school.demo", "Admin123!")
assert admin, "admin login failed"
TOKEN = admin["token"]
print("admin ok, roles:", admin["roles"])

# ---- academic structure
s, years = call("GET", "/academic-years")
year = next((y for y in years if y["name"] == "2026"), None)
if not year:
    _, year = call("POST", "/academic-years", {"name": "2026", "startDate": "2026-01-12",
                                                "endDate": "2026-12-11", "isCurrent": True})
_, terms = call("GET", f"/academic-years/{year['id']}/terms")
if not terms:
    for i, (a, b) in enumerate([("2026-01-12", "2026-04-10"), ("2026-05-04", "2026-08-07"),
                                ("2026-09-07", "2026-12-11")], 1):
        call("POST", f"/academic-years/{year['id']}/terms",
             {"name": f"Term {i}", "startDate": a, "endDate": b, "isCurrent": i == 3})

_, subs = call("GET", "/subjects")
if not subs:
    for code, name in [("ENG", "English"), ("MAT", "Mathematics"), ("SCI", "Integrated Science"),
                       ("SST", "Social Studies"), ("CTS", "Creative & Technology Studies")]:
        call("POST", "/subjects", {"code": code, "name": name})

# ---- staff, one per role
ROLES = [
    ("HEAD_TEACHER", "Grace Phiri", False), ("DEPUTY_HEAD", "Daniel Banda", False),
    ("ADMIN", "Ruth Mwale", False), ("ACCOUNTANT", "Peter Zulu", False),
    ("TEACHER", "Mary Tembo", True), ("CLASS_TEACHER", "John Lungu", True),
    ("LIBRARIAN", "Esther Sakala", False), ("STORE_OFFICER", "Moses Daka", False),
    ("TRANSPORT_OFFICER", "Joseph Mumba", False), ("NURSE", "Agnes Chanda", False),
    ("SECURITY", "Brian Ngoma", False),
]
_, users = call("GET", "/admin/users")
by_email = {u["email"]: u for u in users}
_, staff_all = call("GET", "/staff/all")
staff_by_email = {s.get("email"): s for s in staff_all}
accounts = [("SUPER_ADMIN", "admin@school.demo", "Admin123!")]
class_teacher_staff = None

for role, name, teacher in ROLES:
    email = role.lower().replace("_", ".") + "@summit.test"
    st = staff_by_email.get(email)
    if not st:
        _, st = call("POST", "/staff", {"fullName": name, "email": email, "isTeacher": teacher,
                                        "gender": "F" if name.split()[0] in ("Grace", "Ruth", "Mary", "Esther", "Agnes") else "M",
                                        "phone": "0977000" + str(100 + len(accounts)),
                                        "employmentType": "PERMANENT", "dateJoined": "2024-01-08",
                                        "basicSalary": 8500, "temporaryPassword": PW})
    if not st.get("userId"):
        call("POST", f"/staff/{st['id']}/account", {"temporaryPassword": PW})
        _, st = call("GET", f"/staff/{st['id']}")
    call("PUT", f"/admin/users/{st['userId']}/roles", {"roles": [role]})
    if role == "CLASS_TEACHER":
        class_teacher_staff = st
    accounts.append((role, email, PW))

# ---- classes + pupils
_, classes = call("GET", "/classes")
if not classes:
    for lvl, nm in enumerate(["Grade 1", "Grade 2", "Grade 3", "Grade 4"], 1):
        body = {"name": nm, "stream": "A", "levelOrder": lvl, "capacity": 40}
        if lvl == 1 and class_teacher_staff:
            body["classTeacherId"] = class_teacher_staff["id"]
        call("POST", "/classes", body)
    _, classes = call("GET", "/classes")
g1 = next(c for c in classes if c["name"] == "Grade 1")
# Teachers are scoped to classes they're class teacher of, so give the TEACHER account one too.
_, staff_all = call("GET", "/staff/all")
mary = next((s for s in staff_all if s.get("email") == "teacher@summit.test"), None)
g2 = next((c for c in classes if c["name"] == "Grade 2"), None)
if mary and g2 and not g2.get("classTeacher"):
    call("PUT", f"/classes/{g2['id']}", {"classTeacherId": mary["id"]})

_, pupils = call("GET", "/pupils/all")
if not pupils:
    for i, (nm, g) in enumerate([("Chipo Mwansa", "F"), ("Thandiwe Bwalya", "F"), ("Kondwani Phiri", "M"),
                                 ("Mwila Kunda", "M"), ("Natasha Lungu", "F"), ("Bupe Chola", "F")]):
        call("POST", "/pupils", {"fullName": nm, "gender": g, "dob": f"2019-0{(i % 9) + 1}-15",
                                 "classId": classes[i % 2]["id"], "admittedOn": "2026-01-12",
                                 "status": "ACTIVE"})
    _, pupils = call("GET", "/pupils/all")

# ---- parent
_, gl = call("GET", "/guardians")
gl = gl.get("content", gl) if isinstance(gl, dict) else gl
pemail = "parent@summit.test"
guardian = next((g for g in gl if g.get("email") == pemail), None)
if not guardian:
    _, guardian = call("POST", "/guardians", {"fullName": "Lillian Mwansa", "relationship": "Mother",
                                              "phone": "0977123456", "email": pemail,
                                              "temporaryPassword": PW})
    if not guardian.get("userId"):
        call("POST", f"/guardians/{guardian['id']}/account", {"temporaryPassword": PW})
    chipo = next(p for p in pupils if p["fullName"] == "Chipo Mwansa")
    call("POST", f"/guardians/{guardian['id']}/pupils/{chipo['id']}", {"relationship": "Mother", "isPrimary": True})
accounts.append(("PARENT", pemail, PW))

print("\nACCOUNTS")
for r, e, p in accounts:
    print(f"{r:18} {e:32} {p}")
json.dump(accounts, open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "demo-accounts.json"), "w"), indent=1)
