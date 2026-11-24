"""Create and compare a virtual Stage 5 baseline using the site's real forms."""
import argparse
from datetime import datetime, timedelta, timezone
from hashlib import sha256
from http.cookiejar import CookieJar
from html.parser import HTMLParser
import json
from pathlib import Path
import re
from urllib.error import HTTPError
from urllib.parse import urlencode, urlsplit
from urllib.request import HTTPRedirectHandler, HTTPCookieProcessor, Request, build_opener
from uuid import uuid4

ROOT = Path(__file__).resolve().parents[2]
ZONE = timezone(timedelta(hours=8))
PASSWORD = "DemoPortal!2026"
ROLES = {
    "RESIDENT": ("resident", "/resident"),
    "ADMIN": ("admin", "/admin"),
    "PARTNER": ("worker", "/partner"),
    "RESTAURANT": ("restaurant", "/staff/restaurant"),
    "COURIER": ("courier", "/staff/courier"),
    "CARER": ("carer", "/staff/carer"),
}


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


class FormToken(HTMLParser):
    value = None

    def handle_starttag(self, tag, attrs):
        fields = dict(attrs)
        if tag == "input" and fields.get("name") == "_csrf":
            self.value = fields["value"]


class Portal:
    def __init__(self, base):
        self.base = base
        self.http = build_opener(HTTPCookieProcessor(CookieJar()), NoRedirect())

    def request(self, path, expected=200, data=None, headers=None):
        request = Request(self.base + path, data=data, headers=headers or {})
        try:
            response = self.http.open(request, timeout=20)
        except HTTPError as error:
            response = error
        with response:
            content = response.read()
            if response.status != expected:
                raise AssertionError(f"{path}: expected {expected}, got {response.status}: {content[-300:]!r}")
            return response.headers, content

    def page(self, path, status=200):
        return self.request(path, status)[1].decode("utf-8")

    def action(self, path, fields=None, *, referer=None, expected=302, file=None, csrf=True):
        values = dict(fields or {})
        if csrf:
            token = FormToken()
            token.feed(self.page(referer or path.rsplit("/", 1)[0]))
            assert token.value, path
            values["_csrf"] = token.value
        headers = {}
        if file is None:
            data = urlencode(values, doseq=True).encode()
        else:
            field, image = file
            boundary = uuid4().hex
            pieces = [f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"\r\n\r\n{value}\r\n'.encode()
                      for key, value in values.items()]
            pieces.extend([
                f'--{boundary}\r\nContent-Disposition: form-data; name="{field}"; filename="{image.name}"\r\nContent-Type: image/png\r\n\r\n'.encode(),
                image.read_bytes(),
                f"\r\n--{boundary}--\r\n".encode(),
            ])
            headers["Content-Type"] = f"multipart/form-data; boundary={boundary}"
            data = b"".join(pieces)
        response, payload = self.request(path, expected, data, headers)
        return response.get("Location", ""), payload

    def login(self, account, role, accepted=True, submitted_identity=None):
        fields = {"username": account, "password": PASSWORD}
        if submitted_identity is not None or 'name="identity"' in self.page("/login"):
            fields["identity"] = submitted_identity or role
        url, _ = self.action("/login", fields, referer="/login")
        if accepted:
            assert urlsplit(url).path == "/"
            landing = ROLES[role][1]
            assert urlsplit(self.request("/", 302)[0]["Location"]).path == landing
            self.page(landing)
        else:
            assert urlsplit(url).query == "error", url
            assert "无法登录" in self.page("/login?error")
        return self


def match(pattern, body):
    found = re.search(pattern, body, re.S)
    if not found:
        raise AssertionError(pattern)
    return found.group(1)


def location(client, path, fields, **options):
    return urlsplit(client.action(path, fields, **options)[0]).path


def copy_evidence(client, path):
    return sha256(client.request(path)[1]).hexdigest()


def roles(base):
    users = {role: Portal(base).login(account[0], role) for role, account in ROLES.items()}
    for role, user in users.items():
        for other, (_, entry) in ROLES.items():
            if other != role:
                user.page(entry, 403)
        forged = next(key for key in ROLES if key != role)
        probe = Portal(base)
        if 'name="identity"' in probe.page("/login"):
            probe.login(ROLES[role][0], role, accepted=False, submitted_identity=forged)
        else:
            probe.login(ROLES[role][0], role, submitted_identity=forged)
            probe.page(ROLES[forged][1], 403)
    users["RESIDENT"].page("/roles", 403)
    users["RESIDENT"].action("/logout", expected=403, csrf=False)
    print("PASS six identities, 30 wrong workspaces, six forged identity checks, legacy route and CSRF")
    return users


def create_repair(owner, admin, worker, image):
    path = location(owner, "/resident/repairs", {"facilityId": 2, "locationDetails": "阶段5虚拟楼道",
                    "description": "阶段5基线楼道灯不亮"}, referer="/resident/repairs/new", file=("photo", image))
    key = path.split("/")[-1]
    admin_path, worker_path = f"/admin/repairs/{key}", f"/partner/repairs/{key}"
    admin.action(admin_path + "/accept", {"note": "阶段5基线受理"})
    admin.action(admin_path + "/assign", {"assigneeId": 6})
    worker.action(worker_path + "/result", {"note": "模拟更换灯具，通电正常"}, file=("photo", image))
    admin.action(admin_path + "/inspect", {"note": "阶段5基线验收"})
    return path


def create_meals(owner, restaurant, courier, family, day):
    menu = "/staff/restaurant/meals/menu/1"
    redirect, _ = restaurant.action(menu + "/slot", {"serviceDate": day, "startTime": "08:43",
                                    "endTime": "09:43", "open": "true"}, referer=menu)
    slot = match(r"slotId=(\d+)", redirect)
    restaurant.action(menu + "/supply", {"slotId": slot, "variantId": 2, "supply": "AVAILABLE"}, referer=menu)
    result = []
    for mode in ("DINE_IN", "DELIVERY"):
        resident_menu = "/resident/meals/menu/1"
        review_page = family.page(f"{resident_menu}?itemId=1&slotId={slot}")
        address = match(r'name="deliveryAddress"[^>]*value="([^"]+)"', review_page)
        _, content = family.action(resident_menu + "/review", {"itemId": 1, "slotId": slot, "qty_2": 1,
                                   "mode": mode, "contactName": "课程样例", "contactPhone": "010-5550-0199",
                                   "deliveryAddress": address}, referer=resident_menu, expected=200)
        token = match(r'name="token"[^>]*value="([^"]+)"', content.decode("utf-8"))
        session_token = FormToken()
        session_token.feed(content.decode("utf-8"))
        headers, _ = family.request("/resident/meals/reserve", 302, urlencode(
            {"token": token, "_csrf": session_token.value}).encode())
        path = urlsplit(headers["Location"]).path
        result.append(path)
        staff = path.replace("/resident", "/staff/restaurant")
        for state in ("ACCEPTED", "COOKING", "READY"):
            restaurant.action(staff + "/advance", {"status": state})
        if mode == "DELIVERY":
            restaurant.action(staff + "/assign", {"courierId": 10})
            delivery = path.replace("/resident", "/staff/courier")
            for state in ("PICKED_UP", "IN_TRANSIT", "DELIVERED"):
                courier.action(delivery + "/advance", {"status": state})
            owner.action(path + "/advance", {"status": "CONFIRMED"})
        else:
            for state in ("ARRIVED", "DINED"):
                restaurant.action(staff + "/advance", {"status": state})
    return result


def create_bill(owner, admin, image, now):
    pay_day = now.strftime("%Y-%m-%dT%H:%M")
    due = (now.date() + timedelta(days=25)).isoformat()
    newer = (now.date() + timedelta(days=27)).isoformat()
    form = "/admin/bills/new"
    account = match(r'<option value="(\d+)"[^>]*>[^<]*DEMO-W-001', admin.page(form))
    bill = location(admin, "/admin/bills", {"accountId": account, "periodStart": "2026-09-01",
                    "periodEnd": "2026-09-30", "amount": "52.30", "dueDate": due,
                    "source": "阶段5基线账单第1版", "sample": "true"}, referer=form)
    user_bill = bill.replace("/admin", "/resident")
    owner.action(user_bill + "/payments", {"version": 1, "previousFeedback": 0, "paidAt": pay_day,
                 "amount": "52.30", "note": "阶段5原缴费反馈"}, file=("receipt", image))
    feedback = match(r'name="feedbackId"[^>]*value="(\d+)"', admin.page(bill))
    admin.action(bill + "/review", {"version": 1, "feedbackId": feedback, "decision": "CONFIRMED",
                 "basis": "阶段5凭证核对确认"}, referer=bill)
    admin.action(bill + "/corrections", {"version": 1, "amount": "52.30", "dueDate": newer,
                 "source": "阶段5基线账单第2版", "reason": "阶段5版本校验", "sample": "true"}, referer=bill)
    admin.action(bill + "/reminder-demo", {"day": newer}, referer=bill)
    messages = re.findall(r'href="(/resident/messages/\d+)\?filter=ALL"', owner.page("/resident/messages"))
    notice = next(path for path in messages if f'href="{user_bill}"' in owner.page(path))
    owner.action(notice + "/read", {"filter": "ALL"}, referer=notice)
    return user_bill, user_bill + "/receipts/" + feedback, notice


def create_pet(owner, carer, admin, image, now):
    qualification = admin.page("/admin/pet-qualifications")
    for block in re.findall(r'<li>.*?</li>', qualification, re.S):
        if " · carer</h3>" in block and "已通过" not in block:
            path = match(r'action="(/admin/pet-qualifications/\d+)"', block)
            admin.action(path, {"decision": "APPROVED", "note": "阶段5虚拟养猫资格"}, referer="/admin/pet-qualifications")
    path = location(owner, "/resident/pets", {"petId": 3, "petType": "CAT",
                    "date": (now.date() + timedelta(days=3)).isoformat(), "start": "06:00", "end": "07:00",
                    "durationMinutes": 30, "items": "FEED", "fee": "18.00", "feeBasis": "VISIT",
                    "careCard": "阶段5课程添粮", "address": "虚拟照护地址", "contact": "010-5550-0134",
                    "handover": "虚拟社区当面交接"}, referer="/resident/pets/new")
    work = path.replace("/resident", "/staff/carer")
    carer.action(work + "/apply", {"startTime": "06:00", "note": "阶段5基线申请"})
    app = match(r'/applications/(\d+)/message', carer.page(work))
    owner.action(path + f"/applications/{app}/meeting", {"kind": "MEET",
                 "start": (now - timedelta(minutes=10)).isoformat(timespec="minutes")[:16],
                 "end": (now + timedelta(minutes=10)).isoformat(timespec="minutes")[:16],
                 "note": "阶段5虚拟会面"}, referer=path)
    for actor, route in ((owner, path), (carer, work)):
        actor.action(route + f"/applications/{app}/met", referer=route)
    owner.action(path + f"/applications/{app}/select", referer=path)
    owner.action(path + "/confirm")
    carer.action(work + "/confirm")
    carer.action(work + "/arrive")
    carer.action(work + "/items", {"item": "FEED"})
    carer.action(work + "/leave", {"doors": "true", "petSafe": "true", "note": "阶段5原照护回执"},
                 file=("photo", image))
    owner.action(path + "/verify", {"note": "阶段5本次验收"})
    return path


def verify(base, manifest):
    owner = Portal(base).login("resident", "RESIDENT")
    family = Portal(base).login("family", "RESIDENT")
    outsider = Portal(base).login("outsider", "RESIDENT")
    for path, words in manifest["pages"].items():
        document = owner.page(path)
        for word in words:
            assert word in document, (path, word)
    for path, digest in manifest["uploads"].items():
        assert copy_evidence(owner, path) == digest, path
        outsider.request(path, 404)
    for path in manifest["family"]:
        family.page(path)
        outsider.page(path, 404)
    viewer = Portal(base).login("viewer", "RESIDENT")
    backup = Portal(base).login("courier_backup", "COURIER")
    unassigned = Portal(base).login("unassigned", "PARTNER")
    orders = [path for path in manifest["family"] if path.startswith("/resident/meals/")]
    if orders:
        viewer.page(orders[0])
        viewer.action(orders[-1] + "/advance", {"status": "CONFIRMED"}, referer="/resident", expected=403)
        delivery = orders[-1].replace("/resident", "/staff/courier")
        backup.page(delivery, 404)
        backup.action(delivery + "/advance", {"status": "DELIVERED"}, referer="/staff/courier", expected=404)
    for path in manifest["denied"]:
        unassigned.page(path, 404)
        unassigned.action(path + "/result", {"note": "未派单测试"}, referer="/partner", expected=404)
    for item, expected in ((1, "王阿姨"), (2, "小宇")):
        html = family.page("/resident/meals/menu/1?itemId=" + str(item))
        assert expected in html
    assets = family.request("/resident/meals/menu/1/dishes/1/PROOF")[1]
    assert assets[:8] == b"\x89PNG\r\n\x1a\n"
    outsider.request("/resident/meals/menu/1/dishes/1/PROOF", 404)
    print("PASS original orders, version history, read time, current grants and byte-identical attachments")


def baseline(base, output):
    if output.exists():
        raise SystemExit(f"Baseline already recorded in {output}. Verify it or use a new isolated project.")
    users = roles(base)
    owner, admin = users["RESIDENT"], users["ADMIN"]
    family = Portal(base).login("family", "RESIDENT")
    now = datetime.now(ZONE)
    demo = ROOT / "docs"
    repair = create_repair(owner, admin, users["PARTNER"], demo / "demo-hallway.png")
    meals = create_meals(owner, users["RESTAURANT"], users["COURIER"], family, now.date() + timedelta(days=2))
    pet = create_pet(owner, users["CARER"], admin, demo / "demo-pet-receipt.png", now)
    bill, receipt, notice = create_bill(owner, admin, demo / "demo-utility-receipt.png", now)
    photos = re.findall(r'href="(/resident/repairs/\d+/photos/\d+)"', owner.page(repair))
    uploads = {path: copy_evidence(owner, path) for path in [*photos, pet + "/photo", receipt]}
    manifest = {
        "pages": {
            repair: ["已验收", "阶段5基线受理"],
            meals[0]: ["就餐完成", "南瓜鸡丝软饭", "普通份 300 克"],
            meals[1]: ["用户确认", "南瓜鸡丝软饭", "普通份 300 克", "已送达"],
            pet: ["已验收", "阶段5原照护回执"],
            bill: ["阶段5凭证核对确认", "阶段5版本校验"],
            notice: ["已读时间", "账单到期提醒"],
        },
        "uploads": uploads,
        "family": [*meals, bill],
        "denied": [repair.replace("/resident", "/partner")],
    }
    verify(base, manifest)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("PASS baseline created", ", ".join(manifest["pages"]), output)


def incident_followthrough(base, output):
    if output.exists():
        raise SystemExit(f"Incident already recorded in {output}. Keep the manifest for comparison.")
    owner, admin = Portal(base).login("resident", "RESIDENT"), Portal(base).login("admin", "ADMIN")
    outsider = Portal(base).login("outsider", "RESIDENT")
    second_name = "stage5_reviewer_" + datetime.now(ZONE).strftime("%H%M%S")
    queue = "/admin/registrations"
    admin.action(queue + "/invite", referer=queue)
    invitation = match(r"<code>([a-f0-9-]{36})</code>", admin.page(queue))
    recruit = Portal(base)
    community = match(r'<option value="(\d+)"[^>]*>青禾社区', recruit.page("/register"))
    recruit.action("/register", {"username": second_name, "identity": "ADMIN", "displayName": "阶段5接手管理员",
                                  "communityId": community, "password": PASSWORD, "confirmPassword": PASSWORD,
                                  "invitation": invitation}, referer="/register")
    second = Portal(base).login(second_name, "ADMIN")
    worker = Portal(base).login("worker", "PARTNER")
    repair = create_repair(owner, admin, worker, ROOT / "docs/demo-hallway.png")
    order = repair.split("/")[-1]
    active = "/admin/repairs/" + order
    owner.action(repair + "/feedback", {"kind": "REOPEN", "note": "阶段5复查发现问题仍存在"}, referer=repair)
    respond = match(r'action="(/admin/repairs/\d+/feedback/\d+/respond)"', admin.page(active))
    admin.action(respond, {"note": "现场复核后重新受理", "reopen": "true"}, referer=active)
    assert "重新处理" in owner.page(repair) and "第 2 轮" in owner.page(repair)
    origin = "/admin/incidents/origins/REPAIR/" + order
    detected = match(r'name="detectedAt"[^>]*value="([^"]+)"', admin.page(origin))
    case = location(admin, origin, {"category": "ISSUE_UNRESOLVED", "detectedAt": detected,
                    "severity": "NORMAL", "description": "阶段5跨业务复查：楼道灯再次闪动"},
                    referer=origin, file=("attachment", ROOT / "docs/demo-hallway.png"))
    public = case.replace("/admin", "/resident")

    def revision(actor, route):
        return match(r'name="revision"[^>]*value="(\d+)"', actor.page(route))

    def apply(actor, name, **fields):
        actor.action(case + "/actions", {"action": name, "revision": revision(actor, case), **fields}, referer=case)

    owner.page(public)
    outsider.page(public, 404)
    outsider.request(public + "/attachment", 404)
    handlers = admin.page(case)
    first_id = match(r'<option value="(\d+)"[^>]*>[^<]*社区管理员\s*</option>', handlers)
    next_id = match(r'<option value="(\d+)"[^>]*>[^<]*阶段5接手管理员', handlers)
    apply(admin, "ASSIGN", handlerId=first_id)
    apply(admin, "TRANSFER", handlerId=next_id, internalNote="阶段5交接依据", publicNote="由下一位管理员复查")
    apply(second, "WAIT_RESIDENT", publicNote="请复查楼道照明")
    owner.action(public + "/feedback", {"revision": revision(owner, public), "outcome": "STILL_PRESENT",
                 "note": "仍有短时闪动"}, referer=public)
    apply(second, "SOLVE", publicNote="检查线路接点并完成复测")
    apply(second, "FOLLOW_UP", internalNote="阶段5电话回访", publicNote="居民反馈当前照明正常")
    apply(second, "CLOSE")
    assert "已关闭" in owner.page(public)
    apply(second, "REOPEN", internalNote="再次出现相同现象", publicNote="照明再次异常，重新复查")
    assert "重新打开" in owner.page(public) and "照明再次异常" in owner.page(public)
    assert "阶段5交接依据" in admin.page(case)
    assert "阶段5交接依据" not in owner.page(public)
    assert public in owner.page(repair)
    result = {"repair": repair, "incident": public, "reviewer": second_name,
              "attachment": copy_evidence(owner, public + "/attachment")}
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("PASS repair reopen, non-utility incident creation, attachment scope, assignment, transfer, feedback, close and reopen", result)


def family_and_fees(base, output):
    owner = Portal(base).login("resident", "RESIDENT")
    admin = Portal(base).login("admin", "ADMIN")
    worker = Portal(base).login("worker", "PARTNER")
    home = match(r'href="(/resident/households/\d+)"', owner.page("/resident/households"))
    pet_name = "阶段5虚拟宠物" + datetime.now(ZONE).strftime("%H%M%S")
    owner.action(home + "/items", {"kind": "PET", "name": pet_name, "notes": "猫，仅课程样例"})
    household = owner.page(home)
    assert all(name in household for name in ("王阿姨", "小宇", pet_name))
    assert household.count('<span class="status">宠物</span>') >= 2
    assert pet_name in owner.page("/resident/pets/new")

    date = (datetime.now(ZONE) + timedelta(days=8)).date().isoformat()
    form = "/resident/repairs/book/PRIVATE_DRAINAGE"
    repair = location(owner, form, {"address": "阶段5虚拟住户 2 楼", "startsAt": date + "T14:00",
                      "endsAt": date + "T15:00", "obstruction": "厨房水槽", "symptoms": "排水缓慢"}, referer=form)
    manage, work = (repair.replace("/resident", "/" + role) for role in ("admin", "partner"))
    admin.action(manage + "/accept", {"note": "已核对课程预约"})
    admin.action(manage + "/assign", {"assigneeId": 6})

    def quote(kind, amount, expected=302):
        worker.action(work + "/quote", {"kind": kind, "amount": amount, "note": "仅课程样例金额"},
                      expected=expected)

    def approve():
        path = match(r'action="(/resident/repairs/\d+/quotes/\d+/decide)"', owner.page(repair))
        admin.action(path.replace("/resident", "/admin"), {"decision": "APPROVED"}, referer=manage, expected=403)
        owner.action(path, {"decision": "APPROVED"}, referer=repair)
        return path

    assert "30.00" in owner.page(repair)
    quote("ONSITE", "80", 409)
    approvals = [approve()]
    quote("ONSITE", "80")
    worker.action(work + "/begin", expected=409)
    approvals.append(approve())
    worker.action(work + "/begin")
    quote("EXTRA", "15.50")
    worker.action(work + "/result", {"note": "追加报价还未确认"}, expected=409)
    approvals.append(approve())
    worker.action(work + "/result", {"note": "阶段5疏通复测通过"},
                  file=("photo", ROOT / "docs/demo-hallway.png"))
    admin.action(manage + "/inspect", {"note": "仅居民验收"}, expected=403)
    owner.action(repair + "/inspect", {"note": "水槽恢复排水"})
    timeline = owner.page(repair)
    assert all(value in timeline for value in ("已验收", "30.00", "80.00", "15.50"))
    result = {"household": home, "addedPet": pet_name, "repair": repair, "approvals": approvals, "date": date}
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("PASS multiple household pets, private drainage fees, state guards and resident acceptance", repair)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=("baseline", "verify", "roles", "incident", "family-fees"))
    parser.add_argument("--url", required=True)
    parser.add_argument("--manifest", type=Path, default=Path(".verify/stage5/baseline.json"))
    args = parser.parse_args()
    endpoint = urlsplit(args.url)
    if endpoint.scheme != "http" or endpoint.hostname != "127.0.0.1" or endpoint.port not in (18080, 18081):
        parser.error("Use only an isolated Stage 5 port 18080 or 18081 on 127.0.0.1")
    if args.mode == "baseline":
        baseline(args.url, args.manifest)
    elif args.mode == "verify":
        verify(args.url, json.loads(args.manifest.read_text(encoding="utf-8")))
    elif args.mode == "incident":
        incident_followthrough(args.url, args.manifest)
    elif args.mode == "family-fees":
        family_and_fees(args.url, args.manifest)
    else:
        roles(args.url)


if __name__ == "__main__":
    main()
