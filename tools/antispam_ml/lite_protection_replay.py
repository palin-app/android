import os
import subprocess
from base64 import b64encode
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class GuardDecision:
    dedicated: bool
    full: bool
    proposed: bool
    action: str
    observed: str
    runtime_error: bool

    @property
    def baseline(self):
        return self.dedicated or self.full


def replay_guard(bodies, android_classes):
    cache = Path.home() / ".gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib"
    kotlin = next(cache.glob("2.4.21/*/kotlin-stdlib-2.4.21.jar"))
    source = Path(__file__).with_name("PalinProtectionReference.java")
    result = subprocess.run(
        ["java", "-Dfile.encoding=UTF-8", "-cp", os.pathsep.join(map(str, (android_classes, kotlin))), str(source)],
        input=b"\n".join(b64encode(body.encode("utf-8")) for body in bodies) + b"\n",
        capture_output=True, timeout=360,
    )
    if result.returncode:
        raise RuntimeError(result.stderr.decode("utf-8", errors="replace"))
    decisions = []
    for line in result.stdout.decode("ascii").splitlines():
        dedicated, full, proposed, reason, observed, error = line.split()
        decisions.append(GuardDecision(dedicated == "true", full == "true", proposed == "true", reason, observed,
                                       error == "true"))
    if len(decisions) != len(bodies):
        raise ValueError("The JVM replay must return one decision per submitted body")
    return decisions
