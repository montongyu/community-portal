"""Explicitly prepare the campus test Compose project through the application's forms."""
from datetime import datetime, timedelta
from pathlib import Path
from urllib.parse import urlencode, urlsplit
import json
import re
import runpy
import secrets
import struct
import subprocess
import zlib

ROOT = Path(__file__).resolve().parents[2]
PRIVATE = ROOT / "secrets/campus-test"
EVIDENCE = ROOT / ".verify/campus-test"
PROJECT = "community-portal-campus-test"
MAIN = "江南大学模拟社区"
CONTROL = "栖云对照模拟社区"
ADDRESS = "虚构的青篱街 16 号模拟楼 201"
PHONE = "010-5550-0148"
HOME_NAME = "青篱家庭（模拟）"
ARCHIVE_NAME = "可删除空家庭（模拟）"
RESTAURANT = "青篱校园食堂（模拟）"
WATER = "SIM-CAMPUS-W-016"
ELECTRIC = "SIM-CAMPUS-E-016"
PET_NAME = "云团（模拟）"
PUBLIC_TITLE = "青篱旧书交换（模拟公开）"
PENDING_TITLE = "共享工具角活动（模拟待审核）"
GROUP_NAME = "青篱读书小组（模拟）"
WISH_TITLE = "增设书籍交换架（模拟）"
PARTNER_DETAILS = "/admin/repair-partners"
PET_QUALIFICATION = "/admin/pet-qualifications"
CATALOG = "/admin/community-catalog"
HOUSEHOLDS = "/resident/households"
BILLS = "/admin/bills"
MANUAL = "/admin/utility-reminders"
SQUARE = "/resident/square"
REVIEWS = "/admin/square/reviews"
ROLES = {
    "owner": ("campus_resident", "青篱居民小乔", "RESIDENT"),
    "family": ("campus_family", "青篱家属小禾", "RESIDENT"),
    "invitee": ("campus_invitee", "青篱受邀小川", "RESIDENT"),
    "neighbor": ("campus_neighbor", "青篱邻居小桥", "RESIDENT"),
    "admin": ("campus_admin", "模拟社区管理员", "ADMIN"),
    "kitchen": ("campus_kitchen", "模拟餐厅人员", "RESTAURANT"),
    "courier": ("campus_courier", "模拟配送人员", "COURIER"),
    "repair": ("campus_repair", "模拟维修人员", "PARTNER"),
    "carer": ("campus_carer", "模拟照护者", "CARER"),
    "pending": ("campus_pending", "模拟待审核维修人员", "PARTNER"),
    "outside": ("campus_outside", "栖云对照居民", "RESIDENT"),
    "out_admin": ("campus_out_admin", "栖云对照管理员", "ADMIN"),
}
STAGE5 = runpy.run_path(str(ROOT / "scripts/stage5/portal_acceptance.py"))
Portal, FormToken, match, location, ZONE = (
    STAGE5[key] for key in ("Portal", "FormToken", "match", "location", "ZONE")
)


def docker(*args):
    return subprocess.check_output(
        ["docker", *args], cwd=ROOT, encoding="utf-8", timeout=100
    ).strip()


def write_json(path, data):
    temporary = path.with_suffix(".tmp")
    temporary.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    temporary.replace(path)


def option(html, name):
    return match(r'<option\b[^>]*\bvalue="(\d+)"[^>]*>[^<]*' + re.escape(name) + r'[^<]*</option>', html)


def make_image(path):
    """Create a fictional diagram, with no photographed location or personal information."""
    width, height = 260, 144
    raw = bytearray()
    for y in range(height):
        raw.append(0)
        for x in range(width):
            color = (226, 233, 241)
            if 20 < y < 124 and 26 < x < 234:
                color = (204, 215, 225)
            if 32 < y < 114 and 49 < x < 211 and (x - 49) % 56 < 48:
                color = (123, 148, 170)
            if (x - 104)**2 + (y - 82)**2 < 12**2:
                color = (247, 184, 107)
            raw.extend(color)

    def chunk(kind, value):
        return struct.pack(">I", len(value)) + kind + value + struct.pack(">I", zlib.crc32(kind + value))

    path.write_bytes(
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(raw))
        + chunk(b"IEND", b"")
    )


class Campus:
    def __init__(self):
        self.compose = ("compose", "--env-file", str(PRIVATE / "compose.env"), "-p", PROJECT)
        config = (PRIVATE / "compose.env").read_text(encoding="utf-8")
        self.port = int(match(r"(?m)^APP_PORT=(\d+)\s*$", config))
        assert self.port > 1024 and self.port != 8080, "Choose an isolated loopback port other than 8080."
        self.base = f"http://127.0.0.1:{self.port}"
        self.db = self.verify_isolation()
        EVIDENCE.mkdir(parents=True, exist_ok=True)
        self.manifest = EVIDENCE / "records.json"
        creds = PRIVATE / "accounts.json"
        if self.manifest.exists():
            self.state = json.loads(self.manifest.read_text(encoding="utf-8"))
            assert self.state["project"] == PROJECT and self.state["base"] == self.base
            if self.state.get("active"):
                raise RuntimeError(
                    f"Preparation stopped at {self.state['active']}. Inspect the existing record before resuming."
                )
            self.accounts = json.loads(creds.read_text(encoding="utf-8"))
        else:
            count = self.sql("SELECT (SELECT count(*) FROM community)+(SELECT count(*) FROM portal_account)")
            assert count == "0", "Unknown existing accounts or communities. Preparation made no changes."
            if creds.exists():
                self.accounts = json.loads(creds.read_text(encoding="utf-8"))
            else:
                self.accounts = {
                    key: {"username": name, "displayName": display, "identity": role,
                          "password": secrets.token_urlsafe(18)}
                    for key, (name, display, role) in ROLES.items()
                }
                write_json(creds, self.accounts)
            self.state = {
                "project": PROJECT, "base": self.base,
                "date": datetime.now(ZONE).date().isoformat(), "steps": {},
            }
            write_json(self.manifest, self.state)
        self.start = datetime.fromisoformat(self.state["date"]).date()
        self.image = EVIDENCE / "fictional-fixture.png"
        if not self.image.exists():
            make_image(self.image)
        self.clients = {}

    def verify_isolation(self):
        assert docker(*self.compose, "config", "-q") == ""
        for service, label, destination in (
            ("app", "repair-uploads", "/app/uploads"),
            ("db", "postgres-data", "/var/lib/postgresql/data"),
        ):
            container = docker(*self.compose, "ps", "-q", service)
            assert container and "\n" not in container
            project = docker("inspect", "--format", '{{index .Config.Labels "com.docker.compose.project"}}', container)
            assert project == PROJECT
            mounts = json.loads(docker("inspect", "--format", "{{json .Mounts}}", container))
            assert [(m.get("Name"), m["Destination"]) for m in mounts] == [
                (PROJECT + "_" + label, destination)
            ]
            health = docker("inspect", "--format", "{{.State.Health.Status}}", container)
            assert health == "healthy", service
            if service == "app":
                ports = json.loads(docker("inspect", "--format", "{{json .NetworkSettings.Ports}}", container))
                assert ports["8080/tcp"] == [{"HostIp": "127.0.0.1", "HostPort": str(self.port)}]
            else:
                db = container
        assert Portal(self.base).page("/health").strip() == "ready"
        return db

    def sql(self, read_only_query):
        return docker("exec", self.db, "psql", "-X", "-qAt", "-v", "ON_ERROR_STOP=1", "-U", "community",
                      "-d", "community", "-c", f"BEGIN READ ONLY; {read_only_query}; COMMIT;")

    def once(self, name, action):
        if name not in self.state["steps"]:
            self.state["active"] = name
            write_json(self.manifest, self.state)
            print("Preparing", name, flush=True)
            self.state["steps"][name] = action()
            self.state.pop("active")
            write_json(self.manifest, self.state)
        return self.state["steps"][name]

    def day(self, offset):
        return (self.start + timedelta(days=offset)).isoformat()

    def clock(self, offset=0):
        return (datetime.now(ZONE) + timedelta(minutes=offset)).strftime("%Y-%m-%dT%H:%M")

    def community(self, account, code, name):
        user = self.accounts[account]
        file = PRIVATE / (account + ".bootstrap.properties")
        file.write_text(
            f"community.code={code}\ncommunity.name={name}\nadmin.username={user['username']}\n"
            f"admin.display-name={user['displayName']}\nadmin.password={user['password']}\n",
            encoding="utf-8",
        )
        try:
            docker(*self.compose, "run", "--rm", "--no-deps", "-T", "-v",
                   f"{file}:/run/portal-bootstrap.properties:ro", "app",
                   "--bootstrap-community", "/run/portal-bootstrap.properties")
        finally:
            file.unlink()
        return option(Portal(self.base).page("/register"), name)

    def login(self, account, identity=None, expected=True):
        if account in self.clients and identity is None and expected:
            return self.clients[account]
        user = self.accounts[account]
        client = Portal(self.base)
        href, _ = client.action(
            "/login", {"identity": identity or user["identity"], "username": user["username"],
                       "password": user["password"]}, referer="/login"
        )
        if not expected:
            assert urlsplit(href).query == "error"
            return client
        assert urlsplit(href).path == "/", account
        client.page(STAGE5["ROLES"][user["identity"]][1])
        self.clients[account] = client
        return client

    def register(self, key, community):
        user = self.accounts[key]
        Portal(self.base).action("/register", {
            **user, "communityId": community, "confirmPassword": user["password"]
        }, referer="/register")
        return user["username"]

    def create_accounts(self):
        main_id = self.once("community_main", lambda: self.community("admin", "jiangnan-campus-sim", MAIN))
        outside_id = self.once("community_control", lambda: self.community("out_admin", "qingyun-control-sim", CONTROL))
        admin = self.login("admin")
        for key, (_, _, role) in ROLES.items():
            if role == "ADMIN":
                continue
            self.once("register_" + key, lambda key=key: self.register(key, outside_id if key == "outside" else main_id))
            if role == "RESIDENT":
                continue

            def review():
                self.login(key, expected=False)
                username = re.escape(self.accounts[key]["username"])
                route = match(username + r'</h3>.*?action="(/admin/registrations/\d+)"', admin.page("/admin/registrations"))
                if key != "pending":
                    admin.action(route, {"decision": "ENABLED", "note": "核对虚构资料，启用模拟账号"}, referer="/admin/registrations")
                return route.rsplit("/", 1)[1]

            self.once("review_" + key, review)

    def families(self):
        owner, family, invitee, neighbor = (self.login(key) for key in ("owner", "family", "invitee", "neighbor"))
        self.home = self.once("family", lambda: location(owner, HOUSEHOLDS, {"name": HOME_NAME}))
        self.once("family_archive_practice", lambda: location(neighbor, HOUSEHOLDS, {"name": ARCHIVE_NAME}))
        for key, client in (("family", family), ("invitee", invitee)):
            def invite():
                owner.action(self.home + "/invitations", {"username": self.accounts[key]["username"],
                                                            "relationship": "模拟家庭成员"}, referer=self.home)
                return match(r'action="(/resident/households/invitations/\d+/respond)"', client.page(HOUSEHOLDS))

            invitation = self.once("invitation_" + key, invite)
            if key == "family":
                self.once("invitation_family_accepted",
                          lambda: location(family, invitation, {"decision": "ACCEPTED"}, referer=HOUSEHOLDS))
        panel = owner.page(self.home)
        self.diner = option(panel, self.accounts["owner"]["displayName"])
        self.family_id = option(panel, self.accounts["family"]["displayName"])
        self.once("family_meal_profile", lambda: location(owner, self.home + "/items", {
            "itemId": self.diner, "kind": "MEMBER", "name": self.accounts["owner"]["displayName"],
            "address": ADDRESS, "contact": PHONE, "preferences": "清淡软食", "restrictions": "模拟不吃花生",
        }, referer=self.home))
        self.once("family_pet", lambda: location(owner, self.home + "/items", {
            "kind": "PET", "name": PET_NAME, "notes": "模拟家猫，按卡片定量添粮",
        }, referer=self.home))
        for action in ("VIEW_RECORD", "CREATE_SERVICE", "CONFIRM", "RESCHEDULE", "CANCEL"):
            self.grant("MEAL", self.diner, action)

    def grant(self, area, target, action):
        self.once(f"grant_{area}_{action}", lambda: location(self.login("owner"), self.home + "/grants", {
            "accountId": self.family_id, "targetId": target, "area": area, "action": action,
        }, referer=self.home))

    def meals(self):
        admin, kitchen, owner, family = (self.login(key) for key in ("admin", "kitchen", "owner", "family"))
        def restaurant():
            admin.action(CATALOG + "/restaurants", {"name": RESTAURANT, "address": "虚构的青篱街 8 号餐厅"},
                         referer=CATALOG)
            return option(admin.page(CATALOG), RESTAURANT)

        self.restaurant = self.once("restaurant", restaurant)
        self.once("restaurant_staff", lambda: location(admin, CATALOG + "/assignments", {
            "restaurant": self.restaurant, "staff": self.state["steps"]["review_kitchen"],
        }, referer=CATALOG))
        menu = "/staff/restaurant/meals/menu/" + self.restaurant
        resident = "/resident/meals/menu/" + self.restaurant
        offsets = (4, 5, 6, 8, 9, 10, 12, 13)
        self.slots = {}
        for offset in offsets:
            def slot():
                href, _ = kitchen.action(menu + "/slot", {
                    "serviceDate": self.day(offset), "startTime": "11:00", "endTime": "12:00", "open": "true",
                }, referer=menu)
                return match(r"slotId=(\d+)", href)

            self.slots[offset] = self.once(f"meal_slot_{offset}", slot)
        menu_view = menu + "?slotId=" + self.slots[4]

        def dish(name, ingredients):
            kitchen.action(menu + "/dish", {
                "name": name, "price": "12.00", "ingredients": ingredients, "slotId": self.slots[4],
                "proofNote": "虚构供货单，图片仅供测试", "elderNote": "可选小份", "childNote": "模拟供餐",
            }, referer=menu_view)
            return match(r'id="dish-(\d+)">\s*<h2>' + re.escape(name) + r"</h2>", kitchen.page(menu_view))

        primary = self.once("meal_primary", lambda: dish("桂香南瓜饭（模拟）", "南瓜、米饭"))
        alternate = self.once("meal_alternate", lambda: dish("软糯菌菇饭（模拟）", "菌菇、米饭"))
        for purpose in ("PROOF", "PHOTO"):
            self.once("meal_upload_" + purpose.lower(), lambda: location(kitchen, f"{menu}/dishes/{primary}/asset", {
                "slotId": self.slots[4], "purpose": purpose,
            }, referer=menu_view, file=("photo", self.image)))

        def variant(dish_id, portion, texture):
            kitchen.action(f"{menu}/dishes/{dish_id}/variant", {
                "portion": portion, "texture": texture, "enabled": "true", "slotId": self.slots[4],
            }, referer=menu_view)
            card = match(r'id="dish-' + dish_id + r'">(.*?)(?:</article>|</section>)', kitchen.page(menu_view))
            return match(re.escape(portion + " · " + texture) + r'.*?name="variantId"[^>]*value="(\d+)"', card)

        self.primary = self.once("meal_variant_small", lambda: variant(primary, "小份", "软"))
        large = self.once("meal_variant_large", lambda: variant(primary, "大份", "普通"))
        replacement = self.once("meal_variant_replacement", lambda: variant(alternate, "小份", "软"))

        def supply(offset, key, setting):
            return location(kitchen, menu + "/supply", {
                "slotId": self.slots[offset], "variantId": key, "supply": setting,
            }, referer=menu + "?slotId=" + self.slots[offset])

        for offset in offsets:
            for key in (self.primary, large, replacement):
                self.once(f"meal_supply_{offset}_{key}", lambda: supply(offset, key, "AVAILABLE"))

        def book(client, offset, mode):
            _, response = client.action(resident + "/review", {
                "itemId": self.diner, "slotId": self.slots[offset], "qty_" + self.primary: 1, "mode": mode,
                "contactName": "模拟订餐联系人", "contactPhone": PHONE, "deliveryAddress": ADDRESS,
            }, expected=200, referer=f"{resident}?itemId={self.diner}&slotId={self.slots[offset]}")
            html = response.decode("utf-8")
            token = match(r'name="token"[^>]*value="([^"]+)"', html)
            csrf = FormToken()
            csrf.feed(html)
            headers, _ = client.request("/resident/meals/reserve", 302,
                                        urlencode({"token": token, "_csrf": csrf.value}).encode())
            return urlsplit(headers["Location"]).path

        self.once("meal_dine_waiting", lambda: book(owner, 4, "DINE_IN"))
        delivery = self.once("meal_delivery_waiting_dispatch", lambda: book(family, 5, "DELIVERY"))
        staff = delivery.replace("/resident", "/staff/restaurant")
        for status in ("ACCEPTED", "COOKING", "READY"):
            self.once("meal_delivery_" + status.lower(), lambda: location(kitchen, staff + "/advance", {
                "status": status,
            }, referer=staff))
        self.once("meal_substitute_practice", lambda: book(owner, 6, "DINE_IN"))
        self.once("meal_substitute_sold_out", lambda: supply(6, self.primary, "SOLD_OUT"))

    def pet(self):
        owner, carer, admin = (self.login(key) for key in ("owner", "carer", "admin"))
        def verify_owner():
            return location(admin, PET_QUALIFICATION + "/verify-resident", {
                "username": self.accounts["owner"]["username"], "evidence": "模拟楼栋住户资料已核对",
            }, referer=PET_QUALIFICATION)

        self.once("pet_verify_resident", verify_owner)
        self.once("pet_qualification", lambda: location(carer, "/staff/carer/qualification", {
            "kind": "CAT", "experience": "虚构履约演示，按照护卡添粮、补水和清理",
        }, referer="/staff/carer/qualification"))
        self.once("pet_qualification_review", lambda: location(
            admin, PET_QUALIFICATION + "/" + self.state["steps"]["review_carer"], {
                "decision": "APPROVED", "note": "虚构材料核对完成，启用接单资格",
            }, referer=PET_QUALIFICATION))
        pet_id = option(owner.page("/resident/pets/new"), PET_NAME)
        self.once("pet_waiting_application", lambda: location(owner, "/resident/pets", {
            "petId": pet_id, "petType": "CAT", "date": self.day(5), "start": "09:30", "end": "10:30",
            "durationMinutes": 30, "items": ["FEED", "WATER"], "fee": "18.00", "feeBasis": "VISIT",
            "careCard": "每次模拟添粮并补水", "address": ADDRESS, "contact": PHONE, "handover": "模拟当面交接",
        }, referer="/resident/pets/new"))

    def repairs(self):
        admin, owner = (self.login(key) for key in ("admin", "owner"))
        partner = PARTNER_DETAILS + "/" + self.state["steps"]["review_repair"]
        self.once("repair_partner_profile", lambda: location(admin, partner, {
            "status": "ACTIVE", "organization": "青篱模拟维修组", "contact": PHONE, "coverage": "模拟社区",
            "categories": ["LIGHTING", "DRAINAGE", "WATER_DELIVERY", "PRIVATE_DRAINAGE"], "note": "仅供本机验收",
        }, referer=partner))
        self.once("repair_check_fee", lambda: location(admin, CATALOG + "/repair-check-fee", {
            "amount": "25.00",
        }, referer=CATALOG))
        self.once("repair_waiting_acceptance", lambda: location(owner, "/resident/repairs", {
            "locationDetails": "虚构的青篱街 16 号模拟楼北侧楼梯",
            "description": "【模拟公共报修】北侧楼梯照明不亮，待社区受理。",
        }, referer="/resident/repairs/new", file=("photo", self.image)))

    def utilities(self):
        admin, owner = (self.login(key) for key in ("admin", "owner"))
        link = "/admin/utility-links"
        for kind, number in (("WATER", WATER), ("ELECTRICITY", ELECTRIC)):
            self.once("utility_link_" + kind.lower(), lambda: location(admin, link, {
                "householdId": self.home.rsplit("/", 1)[1], "kind": kind, "number": number, "address": ADDRESS,
            }, referer=link))
        panel = admin.page(BILLS + "/new")
        water, electric = (option(panel, number) for number in (WATER, ELECTRIC))
        for action in ("VIEW_BILL", "RECEIVE_BILL", "PAYMENT_FEEDBACK"):
            self.grant("UTILITY", water, action)
        waiting = self.once("bill_waiting_feedback", lambda: location(admin, BILLS, {
            "accountId": water, "periodStart": self.day(-35), "periodEnd": self.day(-5),
            "amount": "43.60", "dueDate": self.day(3), "source": "模拟水费台账 A，仅供测试",
        }, referer=BILLS + "/new")).replace("/admin", "/resident")
        history = self.once("bill_review_history", lambda: location(admin, BILLS, {
            "accountId": electric, "periodStart": self.day(-66), "periodEnd": self.day(-36),
            "amount": "68.20", "source": "模拟电费台账 B，仅供测试",
        }, referer=BILLS + "/new")).replace("/admin", "/resident")
        admin_history = history.replace("/resident", "/admin")
        self.once("bill_review_history_payment", lambda: location(owner, history + "/payments", {
            "version": 1, "previousFeedback": 0, "paidAt": self.clock(-5),
            "amount": "68.20", "note": "虚构缴费回执",
        }, referer=history, file=("receipt", self.image)))
        self.once("bill_review_history_confirmed", lambda: location(admin, admin_history + "/review", {
            "version": 1, "decision": "CONFIRMED", "basis": "核对模拟凭证与虚构台账",
            "feedbackId": match(r'name="feedbackId"[^>]*value="(\d+)"', admin.page(admin_history)),
        }, referer=admin_history))
        manual = self.once("manual_reminder", lambda: location(admin, MANUAL, {
            "accountId": electric, "category": "OUTAGE_CHECK", "reason": "【模拟】青篱楼栋停电回访",
            "note": "请居民反馈是否恢复供电", "informationAt": self.clock(), "source": "虚构值班电话记录",
        }, referer=MANUAL + "/new"))
        self.once("manual_reminder_sent", lambda: location(admin, manual + "/send", {}, referer=manual))
        def record_message():
            inbox = owner.page("/resident/messages")
            for entry in sorted(set(re.findall(r'href="(/resident/messages/\d+)\?', inbox))):
                if "青篱楼栋停电回访" in owner.page(entry):
                    return entry
            raise ValueError("Owner did not receive the manual reminder.")

        self.once("manual_reminder_message", record_message)
        handler = option(admin.page(manual), self.accounts["admin"]["displayName"])
        self.once("manual_follow_up", lambda: location(admin, manual + "/checks", {
            "status": "FOLLOW_UP", "handlerId": handler, "basis": "模拟回拨核对", "note": "需社区分派后继续核查",
            "result": "模拟接入线路待调查",
        }, referer=manual))
        self.once("incident_waiting_assignment", lambda: location(admin, manual + "/incident", {
            "category": "OUTAGE_CHECK", "detectedAt": self.clock(), "severity": "NORMAL",
            "description": "【模拟异常】青篱楼栋停电，待分派人员跟进。",
        }, referer=manual + "/incident", file=("attachment", self.image)))
        assert waiting in owner.page("/resident/bills")

    def plans(self):
        family = self.login("family")
        dates = [self.start + timedelta(days=offset) for offset in (8, 9, 10)]
        self.once("plan_waiting_generation", lambda: location(family, "/resident/plans", {
            "business": "MEAL", "itemId": self.diner, "startsOn": dates[0].isoformat(),
            "endsOn": dates[-1].isoformat(), "startTime": "11:00", "endTime": "12:00",
            "weekdays": [date.strftime("%A").upper() for date in dates], "restaurantId": self.restaurant,
            "mode": "DINE_IN", "contactName": "模拟周期联系人", "contactPhone": PHONE, "qty-" + self.primary: 1,
        }, referer="/resident/plans/new?business=MEAL"))

    def square(self):
        owner, admin = self.login("owner"), self.login("admin")
        def publish(title, body):
            owner.action(SQUARE + "/new", {
                "title": title, "body": body, "category": "邻里互助", "tags": "校园,模拟",
            }, referer=SQUARE + "/new")
            return match(r'href="(/resident/square/topics/post-\d+)(?:\?[^"]*)?"[^>]*>\s*' + re.escape(title),
                         owner.page(SQUARE + "/mine"))

        public = self.once("post_public", lambda: publish(PUBLIC_TITLE, "虚构的旧书交流活动，欢迎用模拟账号回复或点赞。"))
        pid = public.rsplit("-", 1)[1]
        review = REVIEWS + "/" + pid
        self.once("post_public_approved", lambda: location(admin, review, {
            "version": match(r'name="version"[^>]*value="(\d+)"', admin.page(review)),
            "decision": "APPROVED", "reason": "审核通过，内容为虚构资料",
        }, referer=review))
        self.once("post_pending", lambda: publish(PENDING_TITLE, "请实际使用管理员审核这条虚构投稿。"))
        groups = "/admin/square/groups"

        def group():
            admin.action(groups, {"name": GROUP_NAME, "description": "模拟加入社区读书活动。"}, referer=groups)
            return match(r'href="(/resident/square/groups/\d+)"[^>]*>\s*' + re.escape(GROUP_NAME),
                         owner.page(SQUARE + "/groups"))

        self.once("square_group", group)
        self.once("square_wish", lambda: location(owner, SQUARE + "/wishlist", {
            "title": WISH_TITLE, "description": "模拟愿望，供其他居民支持以及社区管理员记录处理进度。",
        }, referer=SQUARE + "/wishlist"))

    def run(self):
        if self.state.get("complete"):
            print(f"Already prepared. Existing records kept. {self.manifest}")
            return
        self.create_accounts()
        self.families()
        self.meals()
        self.pet()
        self.repairs()
        self.utilities()
        self.plans()
        self.square()
        self.state["complete"] = True
        write_json(self.manifest, self.state)
        print(f"Prepared {self.base}/login. Records: {self.manifest}", flush=True)


if __name__ == "__main__":
    EVIDENCE.mkdir(parents=True, exist_ok=True)
    lock = EVIDENCE / "prepare.lock"
    try:
        with lock.open("x", encoding="utf-8") as marker:
            marker.write("Campus preparation in progress. Verify the existing records before retrying.\n")
    except FileExistsError:
        raise SystemExit(f"Preparation already running or interrupted. See {lock}.")
    try:
        Campus().run()
    finally:
        lock.unlink()
