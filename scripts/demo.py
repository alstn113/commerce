#!/usr/bin/env python3
"""로컬 브라우저 데모를 시작하고 확인하거나 종료합니다."""

import argparse
import fcntl
import hashlib
import json
import os
from pathlib import Path
import signal
import socket
import subprocess
import sys
import time
from urllib.request import urlopen


ROOT = Path(__file__).resolve().parents[1]
STATE_DIR = ROOT / "build" / "demo"
DEMO_URL = "http://127.0.0.1:8000"
PROJECT = "commerce-demo-" + hashlib.sha256(os.fsencode(ROOT)).hexdigest()[:12]
APP_PORTS = {
    "user": 8083,
    "order": 8080,
    "coupon": 8081,
    "notification": 8082,
    "catalog": 8084,
    "display": 8085,
    "gateway": 8000,
}
FAKE_PORTS = {"fake-toss": 19091, "fake-alimtalk": 18085}
INFRA_PORTS = {"mysql": 3306, "kafka": 9092, "valkey": 6379, "valkey-ranking": 6380,
               "valkey-display": 6381, "opensearch": 9200}


def app_jar(name):
    return ROOT / "services" / name / "boot" / "build" / "libs" / f"{name}-service.jar"


def compose(*args, capture_output=False):
    return subprocess.run(
        ["docker", "compose", "--env-file", "tests/images.properties",
         "-f", "infra/demo/compose.yaml", "-p", PROJECT, *args],
        cwd=ROOT, check=True, capture_output=capture_output, text=True,
    )


def running_pid(name, entrypoint):
    pid_file = STATE_DIR / f"{name}.pid"
    if not pid_file.exists():
        return None
    pid = int(pid_file.read_text())
    if pid < 2:
        return None
    command = subprocess.run(["ps", "-p", str(pid), "-o", "command="],
                             capture_output=True, text=True).stdout
    if f" {entrypoint} " in f" {command.strip()} ":
        return pid
    return None


def listening(port):
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=0.3):
            return True
    except OSError:
        return False


def process_entrypoints():
    return {**{name: app_jar(name) for name in APP_PORTS},
            **{name: ROOT / "scripts" / f"{name}.py" for name in FAKE_PORTS}}


def check_ports():
    owned_infra = compose("ps", "--status", "running", "--services", capture_output=True).stdout.splitlines()
    owned_processes = [name for name, entrypoint in process_entrypoints().items() if running_pid(name, entrypoint)]
    conflicts = [f"{port} ({name})" for name, port in {**APP_PORTS, **FAKE_PORTS, **INFRA_PORTS}.items()
                 if name not in owned_infra and name not in owned_processes and listening(port)]
    if conflicts:
        ports = ", ".join(conflicts)
        raise RuntimeError(f"다른 프로세스가 데모 포트를 사용 중입니다 · {ports}")


def start_process(name, entrypoint, port, command, env):
    if running_pid(name, entrypoint) is not None:
        return
    if listening(port):
        raise RuntimeError(f"{port}번 포트를 다른 프로세스가 사용 중입니다 ({name}).")
    with (STATE_DIR / f"{name}.log").open("ab") as log:
        process = subprocess.Popen(command, cwd=ROOT, env=env, stdin=subprocess.DEVNULL,
                                   stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
    (STATE_DIR / f"{name}.pid").write_text(str(process.pid))


def wait_for_processes(processes):
    deadline = time.monotonic() + 120
    pending = list(processes)
    while pending and time.monotonic() < deadline:
        for name, entrypoint, port in pending[:]:
            if running_pid(name, entrypoint) is None:
                raise RuntimeError(f"{name} 시작 실패. {STATE_DIR / (name + '.log')}를 확인하세요.")
            if listening(port):
                pending.remove((name, entrypoint, port))
        if pending:
            time.sleep(1)
    if pending:
        names = ", ".join(name for name, _, _ in pending)
        raise RuntimeError(f"{names} 시작 대기 시간이 지났습니다. {STATE_DIR}의 로그를 확인하세요.")


def check():
    try:
        with urlopen(f"{DEMO_URL}/demo/", timeout=5) as response:
            response.read(1)
        with urlopen(f"{DEMO_URL}/api/v1/products?size=1", timeout=5) as response:
            products = json.load(response)
    except OSError as exc:
        raise RuntimeError(f"데모에 접속할 수 없습니다. {STATE_DIR}의 로그를 확인하세요.") from exc
    if not products.get("items"):
        raise RuntimeError("조회할 상품이 없습니다. demo.py start로 시드를 넣으세요.")
    print(f"데모 화면과 시드 상품 조회를 확인했습니다. {DEMO_URL}/demo/")


def start(fresh):
    check_ports()
    if fresh:
        stop_processes()
        print("이 체크아웃의 데모 컨테이너와 볼륨을 초기화합니다.", flush=True)
        compose("down", "--volumes")
        for name in ("seed.json", "seed.env"):
            (STATE_DIR / name).unlink(missing_ok=True)

    env = os.environ.copy()
    env.setdefault("DEMO_SEED_CONFIG", str(STATE_DIR / "seed.json"))
    env.setdefault("DEMO_SEED_STATE", str(STATE_DIR / "seed.env"))
    env.setdefault("DEMO_ADMIN_PASSWORD", env.get("USER_LOCAL_ADMIN_PASSWORD", "local-admin-1234"))
    env.setdefault("USER_LOCAL_ADMIN_PASSWORD", env["DEMO_ADMIN_PASSWORD"])

    compose("up", "--build", "--wait", "--wait-timeout", "120")
    databases = ("order", "user", "coupon", "notification", "display")
    sql = "; ".join(f"CREATE DATABASE IF NOT EXISTS {name}_db" for name in databases)
    compose("exec", "-T", "mysql", "mysql", "-uroot", "-proot", "-e", sql)
    # 앱이 토픽을 먼저 자동 생성하면 파티션 하나로 시작할 수 있습니다.
    for topic in ("order-events", "product-events"):
        compose("exec", "-T", "kafka", "/opt/kafka/bin/kafka-topics.sh", "--bootstrap-server",
                "localhost:9092", "--create", "--if-not-exists", "--topic", topic,
                "--partitions", "3", "--replication-factor", "1")

    subprocess.run(["./gradlew", "bootJar"], cwd=ROOT, check=True)
    java_home = env.get("JAVA_HOME")
    java = str(Path(java_home) / "bin" / "java") if java_home else "java"
    processes = []
    for name, port in FAKE_PORTS.items():
        script = ROOT / "scripts" / f"{name}.py"
        start_process(name, script, port, [sys.executable, str(script), "--port", str(port)], env)
        processes.append((name, script, port))
    for name, port in APP_PORTS.items():
        jar = app_jar(name)
        start_process(name, jar, port, [java, "-jar", str(jar), "--spring.profiles.active=local",
                                       "--server.address=127.0.0.1"], env)
        processes.append((name, jar, port))
    wait_for_processes(processes)

    # API를 통해 상품과 쿠폰을 넣어 색인과 이벤트가 실제 데모 경로를 거치게 합니다.
    env["GATEWAY"] = DEMO_URL
    subprocess.run([str(ROOT / "scripts" / "demo-seed.sh")], cwd=ROOT, env=env, check=True)
    check()
    print(f"서비스 로그 · {STATE_DIR}")


def stop_processes():
    entrypoints = process_entrypoints()
    for name, entrypoint in entrypoints.items():
        pid = running_pid(name, entrypoint)
        if pid is not None:
            try:
                os.kill(pid, signal.SIGTERM)
            except ProcessLookupError:
                pass

    deadline = time.monotonic() + 30
    while any(running_pid(name, path) for name, path in entrypoints.items()):
        if time.monotonic() >= deadline:
            raise RuntimeError(f"종료 대기 시간이 지났습니다. {STATE_DIR}의 로그를 확인하세요.")
        time.sleep(0.5)

    for name in entrypoints:
        (STATE_DIR / f"{name}.pid").unlink(missing_ok=True)


def stop():
    stop_processes()
    compose("stop")
    print("데모를 종료했습니다. 컨테이너 볼륨은 보관됩니다. 모의 PG와 알림톡의 메모리 기록은 종료와 함께 사라집니다.")


def main():
    parser = argparse.ArgumentParser(
        description=__doc__,
        epilog="JDK 25, Docker Compose, curl이 필요합니다. 첫 실행은 이미지와 nori 플러그인을 받습니다. "
               "실행 뒤 둘러보기에서 구매·취소를 해보세요. 모의 알림톡 접수는 "
               "http://127.0.0.1:18085/deliveries에서 확인할 수 있습니다. "
               "기본 관리자 계정은 admin@commerce.local / local-admin-1234입니다.",
    )
    parser.add_argument("command", choices=("start", "check", "stop"), nargs="?", default="start",
                        help="start 인프라·서비스 시작과 시드, check 화면·상품 확인, stop 데이터 보존 종료")
    parser.add_argument("--fresh", action="store_true", help="start 전에 이 체크아웃의 데모 볼륨을 삭제하고 다시 시드")
    args = parser.parse_args()
    if args.fresh and args.command != "start":
        parser.error("--fresh는 start에서만 사용할 수 있습니다.")
    STATE_DIR.mkdir(parents=True, exist_ok=True)
    try:
        with (STATE_DIR / "operation.lock").open("w") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            if args.command == "start":
                start(args.fresh)
            elif args.command == "check":
                check()
            else:
                stop()
    except BlockingIOError:
        parser.exit(1, "다른 데모 명령이 실행 중입니다.\n")
    except subprocess.CalledProcessError as exc:
        detail = exc.stderr.strip() if exc.stderr else str(exc)
        parser.exit(1, f"데모 명령 실패 · {detail}\n")
    except (OSError, RuntimeError, ValueError) as exc:
        parser.exit(1, f"데모 명령 실패 · {exc}\n")


if __name__ == "__main__":
    main()
