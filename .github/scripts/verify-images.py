"""Check production image layers offline. Do not start a container or log file contents."""

import io
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tarfile
import tempfile
import zipfile


FORBIDDEN_PATH = re.compile(
    r"(^|/)(src/test|tests?|test-classes|fixtures?|legacy/declarations|surefire-reports|"
    r"\.git|\.env[^/]*|\.npmrc|settings\.xml|application-(local|test)\.[^/]+|"
    r"h2-integration\.properties|api-fixture\.sql)(/|$)|"
    r"(?-i:Test|Tests|TestSupport)\.class$|\.(pem|key|p12|pfx|jks|dump|backup|map|test\.mjs|postman_\w+\.json)$",
    re.I,
)
TEST_JAR = re.compile(r"^BOOT-INF/lib/(junit-|mockito-|spring-(boot-)?test-|h2-|org\.jacoco\.)")
SECRET = re.compile(
    rb"-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----|"
    rb"(?:gh[pousr]_|github_pat_)[A-Za-z0-9_]{30,}|AKIA[A-Z0-9]{16}|"
    rb"(?:postgres(?:ql)?|https?)://[^/\s:@]+:[^/\s@]+@|"
    rb"\$\{[A-Z0-9_]*(?:PASSWORD|SECRET|PRIVATE_KEY|PII_KEY|TOKEN):[^}\s]+}|"
    rb"(?m:^\s*[\w.-]*(?:password|secret|private[_-]?key|access[_-]?token)\s*=\s*[^\s$#])",
    re.I,
)
FIXTURE = re.compile(rb"peoplebase_api_ci|api-fixture\.sql|legacy/declarations/|peoplebase_declarations_upgrade_|synthetic-postman")
WEB = "usr/share/nginx/html/"


def require(condition, reason):
    if not condition:
        raise SystemExit("Image verification failed: " + reason)


def check_data(data):
    require(not SECRET.search(data), "possible embedded credential")
    require(not FIXTURE.search(data), "test data marker")


def check_jar(data):
    resources = Path("backend/src/main/resources")
    expected = {p.relative_to(resources).as_posix(): p.read_bytes()
                for p in (resources / "db/migration").glob("*.sql")}
    with zipfile.ZipFile(io.BytesIO(data)) as jar:
        names = jar.namelist()
        require("BOOT-INF/classes/application.properties" in names, "missing application configuration")
        for name in names:
            require(not FORBIDDEN_PATH.search(name), "forbidden JAR entry")
            require(not TEST_JAR.search(name), "test dependency in runtime JAR")
            if name.endswith(".sql"):
                path = name.removeprefix("BOOT-INF/classes/")
                require(expected.pop(path, None) == jar.read(name), "unexpected or modified migration")
            if name.startswith("BOOT-INF/classes/"):
                check_data(jar.read(name))
        require(not expected, "missing production migrations")
        return sum(name.endswith(".sql") for name in names)


def verify(service, tag):
    image = f"peoplebase-{service}:{tag}"
    with tempfile.TemporaryDirectory() as tmp:
        archive = Path(tmp) / "image.tar"
        subprocess.run(["docker", "image", "save", "-o", str(archive), image], check=True)
        with tarfile.open(archive) as saved:
            manifest, = json.load(saved.extractfile("manifest.json"))
            config = saved.extractfile(manifest["Config"]).read()
            # An OCI index ID may differ from the platform-specific config digest.
            image_info, = json.loads(subprocess.check_output(["docker", "image", "inspect", image]))
            digest = image_info["Id"]
            settings = json.loads(config)
            layers = image_info["RootFS"]["Layers"]
            require(layers == settings["rootfs"]["diff_ids"]
                    and len(layers) == len(manifest["Layers"]), "unexpected image layers")
            check_data(config)
            for entry in settings["config"].get("Env") or []:
                require(not re.search(r"PASSWORD|SECRET|TOKEN|PRIVATE_KEY|PII_KEY", entry.partition("=")[0], re.I),
                        "sensitive environment variable")
            migrations = 0
            assets = 0
            index = False
            # Inspect every layer, including files removed by later Dockerfile instructions.
            for layer in manifest["Layers"]:
                with tarfile.open(fileobj=saved.extractfile(layer), mode="r|*") as files:
                    for member in files:
                        name = member.name.removeprefix("./")
                        require(not re.search(r"(^|/)(src/test/|legacy/declarations/|api-fixture\.sql$|\.env($|\.))", name),
                                "test or environment file in image layer")
                        if not name.startswith(("app/", WEB, "etc/nginx/")):
                            continue
                        require(not FORBIDDEN_PATH.search(name), "forbidden application file")
                        if not member.isfile():
                            continue
                        data = files.extractfile(member).read()
                        if name == "app/app.jar":
                            migrations = check_jar(data)
                        else:
                            check_data(data)
                            if name == WEB + "index.html":
                                index = b"/assets/" in data
                            if name.startswith(WEB + "assets/") and name.endswith(".js") and data:
                                assets += 1
            if service == "backend":
                require(migrations > 0, "runtime JAR or migrations missing")
                details = f"{migrations} production migrations matched byte for byte"
            else:
                require(index and assets, "missing Vite index or JavaScript bundle")
                details = f"Vite index and {assets} JavaScript assets"
            line = f"{service} {digest} - {len(manifest['Layers'])} layers checked, {details}"
            print(line, flush=True)
            if "GITHUB_STEP_SUMMARY" in os.environ:
                with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
                    print("- " + line, file=summary)


if __name__ == "__main__":
    for service in ("backend", "frontend"):
        verify(service, sys.argv[1])
