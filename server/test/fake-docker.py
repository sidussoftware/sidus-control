"""A fake Docker API on a Unix socket, for the tests of status. Usage: fake-docker.py <socket> [mode…]

Modes: empty (no containers), just-stopped (the list says that all run), partial (statistics with holes),
bad-id-newline, hang (never answers), hang-stats, slow (4.5 s for each answer), gone (one container is removed after the list),
gone-stats (one is removed after its details), broken (the details fail), garbage (the details have the wrong types),
bad-id, many (60 containers). The answers have the shape of the real ones, with secrets where Docker keeps them.
"""

import json
import socketserver
import sys
import time
from http.server import BaseHTTPRequestHandler

SECRET = "TOPSECRET"
MODES = sys.argv[2:]


def container(number, name, state="running", health=None, exit_code=0, restarts=0, policy="unless-stopped",
              started="2026-12-08T10:00:00.123456789Z", project="kutt", service="app", stats=None):
    labels = {"token": SECRET}
    if project:
        labels |= {"com.docker.compose.project": project, "com.docker.compose.service": service}
    details_state = {"Status": state, "Running": state == "running", "ExitCode": exit_code, "Error": "",
                     "StartedAt": started, "FinishedAt": "0001-01-01T00:00:00Z"}
    if health:
        details_state["Health"] = {"Status": health, "FailingStreak": 0, "Log": [{"ExitCode": 0, "Output": SECRET}]}
    return {
        "details": {
            "Id": f"{number:064x}",
            "Name": "/" + name,
            "Path": "serve",
            "Args": ["--password", SECRET],
            "State": details_state,
            "RestartCount": restarts,
            "Image": "sha256:" + "0" * 64,
            "HostConfig": {"Binds": [f"/srv/{SECRET}:/data"], "RestartPolicy": {"Name": policy}},
            "Mounts": [{"Type": "bind", "Source": "/srv/" + SECRET, "Destination": "/data"}],
            "Config": {"Env": ["DB_PASSWORD=" + SECRET], "Cmd": [SECRET], "Image": "kutt/kutt:v3.2.6",
                       "Labels": labels},
        },
        "stats": stats,
    }


def stats(cpu, usage, memory):
    return {"cpu_stats": {"cpu_usage": {"total_usage": cpu}, "online_cpus": 4},
            "memory_stats": {"usage": usage, "stats": memory, "limit": 16868573184}}


CGROUP_V2 = stats(123456789012, 50_000_000, {"anon": 1, "inactive_file": 8_000_000})
# cgroup v1 has both, and only the total counts
CGROUP_V1 = stats(5000, 30_000_000, {"inactive_file": 1, "total_inactive_file": 10_000_000})

# A stopped container answers like this: zeros and no memory
NO_STATS = {"cpu_stats": {"cpu_usage": {"total_usage": 0}}, "memory_stats": {}}

CONTAINERS = [
    container(1, "kutt-app-1", health="healthy", stats=CGROUP_V2),
    container(2, "kutt-db-1", service="db", stats=CGROUP_V1),
    container(3, "kutt-worker-1", state="exited", health="unhealthy", exit_code=137, service="worker", stats=CGROUP_V2),
    container(4, "kutt-cron-1", state="restarting", exit_code=1, restarts=7, policy="always", service="cron", stats=CGROUP_V2),
    container(5, "plain", health="none", policy="", project=None, stats=CGROUP_V2),
    container(6, 'we"ird $(id) `id` \\n nàme', state="created", policy="no", started="0001-01-01T00:00:00Z",
              project='pro"ject', service="é"),
]
if "many" in MODES:
    CONTAINERS = [container(n, f"app-{n}", health="healthy", stats=CGROUP_V2) for n in range(1, 61)]

if "empty" in MODES:
    CONTAINERS = []
if "partial" in MODES:
    # app-1 has no memory, db-1 no CPU, plain has just stopped
    CONTAINERS[0]["stats"] = {"cpu_stats": CGROUP_V2["cpu_stats"], "memory_stats": {}}
    CONTAINERS[1]["stats"] = {"memory_stats": CGROUP_V1["memory_stats"]}
    CONTAINERS[4]["stats"] = NO_STATS


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if "hang" in MODES or ("hang-stats" in MODES and "/stats" in self.path and f"{1:064x}" in self.path):
            time.sleep(60)
        if "slow" in MODES:
            time.sleep(4.5)
        if self.path == "/containers/json?all=1":
            entries = [{"Id": c["details"]["Id"], "Command": SECRET,
                        "State": "running" if "just-stopped" in MODES else c["details"]["State"]["Status"],
                        "Labels": c["details"]["Config"]["Labels"], "Mounts": c["details"]["Mounts"]}
                       for c in CONTAINERS]
            if "bad-id" in MODES:
                entries[0]["Id"] = "../" + SECRET
            if "bad-id-newline" in MODES:
                entries[0]["Id"] = "0" * 63 + "\n"
            return self.answer(200, entries)
        _, _, number, what = self.path.split("?")[0].split("/")
        found = next((c for c in CONTAINERS if c["details"]["Id"] == number), None)
        if not found:
            return self.answer(404, {"message": "No such container: " + number})
        name = found["details"]["Name"]
        if (what == "json" and "gone" in MODES and name == "/kutt-worker-1") or (
                what == "stats" and "gone-stats" in MODES and name == "/kutt-app-1"):
            return self.answer(404, {"message": "No such container: " + number})
        if what == "stats":
            return self.answer(200, found["stats"] or NO_STATS)
        if "broken" in MODES:
            return self.answer(500, {"message": SECRET})
        if "garbage" in MODES:
            return self.answer(200, found["details"] | {"Name": {"x": SECRET}})
        return self.answer(200, found["details"])

    def answer(self, code, body):
        data = (json.dumps(body) + "\n").encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):
        pass


class Server(socketserver.ThreadingUnixStreamServer):
    daemon_threads = True
    request_queue_size = 200


Server(sys.argv[1], Handler).serve_forever()
