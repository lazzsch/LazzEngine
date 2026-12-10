import { spawn } from "node:child_process";
import { createServer } from "node:http";
import { createWriteStream, existsSync, mkdirSync, copyFileSync, readFileSync, writeFileSync, unlinkSync, readdirSync, statSync, rmSync } from "node:fs";
import { createHash } from "node:crypto";
import { join, dirname } from "node:path";
import { fileURLToPath } from "node:url";
import readline from "node:readline";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..");

const args = process.argv.slice(2);
const version = args.includes("--version") ? args[args.indexOf("--version") + 1] : "1.21.10";
const scenario = args.includes("--scenario") ? args[args.indexOf("--scenario") + 1] : "boot";
const cycles = args.includes("--cycles") ? Number(args[args.indexOf("--cycles") + 1]) : 0;

const serverDir = join(root, ".integration", `paper-${version}`);
const modulesDir = join(serverDir, "plugins", "LazzEngine", "modules");
const artifactDir = join(root, ".integration", "artifacts");
const logDir = join(root, ".integration", "logs");
mkdirSync(logDir, { recursive: true });

const stamp = new Date().toISOString().replace(/[:.]/g, "-");
const logPath = join(logDir, `${version}-${scenario}-${stamp}.log`);
const logStream = createWriteStream(logPath, { flags: "a" });

if (scenario === "persistence") {
  rmSync(join(serverDir, "plugins", "LazzEngine", "module-data", "lazzpersist"), {
    recursive: true,
    force: true
  });
}

let discordMock = null;
let discordRequests = [];
let discordUpdates = [];
if (scenario === "discord") {
  const configDir = join(serverDir, "plugins", "LazzEngine");
  mkdirSync(configDir, { recursive: true });
  const config = `server:
  id: "harness-discord"
  name: "Harness Discord"
  environment: "TESTING"

diagnostics:
  enabled: true
  capture:
    minimum-severity: "WARNING"
  storage:
    enabled: false
  discord:
    enabled: true
    username: "LazzEngine Harness"
    notifications:
      new-incidents: true
      severity-escalation: true
      resolved-incidents: true
      recovery: true
      summaries: false
    rate-limit:
      enabled: true
      minimum-interval-seconds: 0
      maximum-messages-per-minute: 10
    message-updates:
      enabled: true
      interval-seconds: 15
    destinations:
      errors:
        enabled: true
        webhook-env: "LAZZ_DISCORD_ERRORS_WEBHOOK"
        severities:
          - ERROR
          - CRITICAL
        minimum-interval-seconds: 0
        maximum-messages-per-minute: 10
`;
  writeFileSync(join(configDir, "diagnostics.yml"), config);

  discordMock = createServer((request, response) => {
    let body = "";
    request.on("data", (chunk) => (body += chunk.toString()));
    request.on("end", () => {
      if (request.method === "PATCH") {
        discordUpdates.push(body);
      } else {
        discordRequests.push(body);
      }
      response.writeHead(200, { "Content-Type": "application/json" });
      response.end(JSON.stringify({ id: String(discordRequests.length + discordUpdates.length) }));
    });
  });
  await new Promise((resolve) => discordMock.listen(0, "127.0.0.1", resolve));
  const port = discordMock.address().port;
  process.env.LAZZ_DISCORD_ERRORS_WEBHOOK = `http://127.0.0.1:${port}/webhook`;
  logStream.write(`DISCORD mock=http://127.0.0.1:${port}/webhook\n`);
}

const javaArgs = ["-Xms512M", "-Xmx1G", "-jar", `paper-${version}.jar`, "--nogui"];
if (process.env.JFR) {
  const jfrPath = join(logDir, `threads-${version}-${stamp}.jfr`);
  javaArgs.splice(2, 0, `-XX:StartFlightRecording=filename=${jfrPath},settings=profile,dumponexit=true`);
}
const child = spawn("java", javaArgs, {
  cwd: serverDir,
  stdio: ["pipe", "pipe", "pipe"],
  windowsHide: true
});

let output = "";
const waiters = [];

function stripAnsi(value) {
  return value.replace(/\x1b\[[0-9;]*m/g, "");
}

function feed(stream) {
  const rl = readline.createInterface({ input: stream });
  rl.on("line", (line) => {
    const clean = stripAnsi(line);
    output += clean + "\n";
    logStream.write(clean + "\n");
    process.stdout.write(`[${version}] ${clean}\n`);

    for (let i = waiters.length - 1; i >= 0; i--) {
      const waiter = waiters[i];
      if (matches(clean, waiter.pattern)) {
        waiters.splice(i, 1);
        clearTimeout(waiter.timer);
        waiter.resolve(clean);
      }
    }
  });
}

feed(child.stdout);
feed(child.stderr);

function matches(text, pattern) {
  return pattern instanceof RegExp ? pattern.test(text) : text.includes(pattern);
}

function waitFor(pattern, timeoutMs = 60_000) {
  if (matches(output, pattern)) return Promise.resolve(pattern);
  return new Promise((resolve, reject) => {
    const waiter = { pattern, resolve, timer: null };
    waiter.timer = setTimeout(() => {
      const idx = waiters.indexOf(waiter);
      if (idx >= 0) waiters.splice(idx, 1);
      reject(new Error(`timeout waiting for '${pattern}'`));
    }, timeoutMs);
    waiters.push(waiter);
  });
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function countMatches(pattern) {
  if (pattern instanceof RegExp) {
    return (output.match(new RegExp(pattern.source, pattern.flags.includes("g") ? pattern.flags : pattern.flags + "g")) || []).length;
  }
  return output.split(pattern).length - 1;
}

async function waitForCount(pattern, minimum, timeoutMs = 60_000) {
  const start = Date.now();
  while (Date.now() - start < timeoutMs) {
    if (countMatches(pattern) >= minimum) return;
    await sleep(100);
  }
  throw new Error(`timeout waiting for count ${minimum} of '${pattern}'`);
}

function send(command) {
  logStream.write(`> ${command}\n`);
  process.stdout.write(`[${version}] > ${command}\n`);
  child.stdin.write(command + "\n");
}

async function command(command, marker, timeoutMs = 60_000) {
  send(command);
  await sleep(150);
  send(`say ${marker}`);
  await waitFor(marker, timeoutMs);
  await sleep(300);
}

function sha256(path) {
  return createHash("sha256").update(readFileSync(path)).digest("hex");
}

function moduleJar(id) {
  return join(modulesDir, `${id}.jar`);
}

function pending(id) {
  return join(modulesDir, `${id}.jar.pending`);
}

function installKinds(kind) {
  const source = {
    v1: join(artifactDir, "lazz-pvp-v1.jar"),
    v2: join(artifactDir, "lazz-pvp-v2.jar"),
    badApi: join(artifactDir, "lazz-pvp-bad-api.jar"),
    badEnable: join(artifactDir, "lazz-pvp-bad-enable.jar"),
    badDisable: join(artifactDir, "lazz-pvp-bad-disable.jar"),
    badOnload: join(artifactDir, "lazz-pvp-bad-onload.jar")
  }[kind];
  if (!source) throw new Error(`unknown artifact kind ${kind}`);
  copyFileSync(source, pending("lazzpvp"));
}

async function metricSnapshot(label) {
  await command("lazzmetrics", `M-${label}-${Date.now()}`, 30_000);
}

async function jcmd(args) {
  return new Promise((resolve) => {
    const proc = spawn("jcmd", [String(child.pid), ...args], { windowsHide: true });
    let text = "";
    proc.stdout.on("data", (d) => (text += d.toString()));
    proc.stderr.on("data", (d) => (text += d.toString()));
    proc.on("close", () => resolve(text));
  });
}

async function stop() {
  try {
    send("stop");
  } catch {}
  await new Promise((resolve) => {
    const timer = setTimeout(() => {
      try { child.kill("SIGKILL"); } catch {}
      resolve();
    }, 60_000);
    child.once("exit", () => {
      clearTimeout(timer);
      resolve();
    });
  });
  logStream.end();
}

try {
  await waitFor(/Done \(/, 180_000);
  await waitFor("Module system ready", 120_000).catch(() => {
    logStream.write("WARN: 'Module system ready' not observed\n");
  });
  await sleep(1_000);

  await command("lazz modules health", `H0-${Date.now()}`, 30_000);
  await command("lazzprobe identity", `P0-${Date.now()}`, 30_000);
  await command("lazzprobe version", `V0-${Date.now()}`, 30_000);
  await command("lazzprobe tag", `T0-${Date.now()}`, 30_000);
  await command("lazzprobe status", `S0-${Date.now()}`, 30_000);
  await command("lazzapisample", `A0-${Date.now()}`, 30_000);
  await command("lazzrc3", `RC3-${Date.now()}`, 30_000);
  await command("lazz modules diagnose lazzchat", `C0-${Date.now()}`, 30_000);
  await metricSnapshot("before");

  await command("lazz modules reload lazzapisample", `API0-${Date.now()}`, 90_000);
  await sleep(3_000);

  if (scenario === "hotreload") {
    const beforeHash = sha256(moduleJar("lazzpvp"));
    installKinds("v2");
    await command("lazz modules update lazzpvp", `U-${Date.now()}`, 90_000);
    await sleep(8_000);
    await command("lazzprobe version", `V1-${Date.now()}`, 30_000);
    await command("lazzprobe tag", `T1-${Date.now()}`, 30_000);
    await command("lazzprobe status", `S1-${Date.now()}`, 30_000);
    await command("lazz modules diagnose lazzchat", `C1-${Date.now()}`, 30_000);
    await command("lazz modules diagnose lazzpvp", `D1-${Date.now()}`, 30_000);
    await command("lazz modules health", `H1-${Date.now()}`, 30_000);
    await metricSnapshot("after");
    logStream.write(`HASH before=${beforeHash} after=${sha256(moduleJar("lazzpvp"))}\n`);
  }

  if (scenario === "failures") {
    const v2Hash = sha256(moduleJar("lazzpvp"));

    // Corrupted jar
    writeFileSync(pending("lazzpvp"), "not a jar");
    await command("lazz modules update lazzpvp", `F-corrupt-${Date.now()}`, 60_000);
    await sleep(2_000);
    logStream.write(`HASH corrupt-unchanged=${sha256(moduleJar("lazzpvp")) === v2Hash}\n`);

    // Incompatible API (missing public method)
    installKinds("badApi");
    await command("lazz modules update lazzpvp", `F-api-${Date.now()}`, 90_000);
    await sleep(2_000);
    await command("lazzprobe version", `F-api-probe-${Date.now()}`, 30_000);
    logStream.write(`HASH api-unchanged=${sha256(moduleJar("lazzpvp")) === v2Hash}\n`);

    // onLoad failure
    installKinds("badOnload");
    await command("lazz modules update lazzpvp", `F-onload-${Date.now()}`, 120_000);
    await sleep(4_000);
    await command("lazzprobe version", `F-onload-probe-${Date.now()}`, 30_000);
    logStream.write(`HASH onload-unchanged=${sha256(moduleJar("lazzpvp")) === v2Hash}\n`);

    // onEnable failure
    installKinds("badEnable");
    await command("lazz modules update lazzpvp", `F-onenable-${Date.now()}`, 120_000);
    await sleep(4_000);
    await command("lazzprobe version", `F-onenable-probe-${Date.now()}`, 30_000);
    logStream.write(`HASH onenable-unchanged=${sha256(moduleJar("lazzpvp")) === v2Hash}\n`);

    // onDisable failure: update to the bad version, then reload it and restore v2.
    installKinds("badDisable");
    await command("lazz modules update lazzpvp", `F-ondisable-${Date.now()}`, 120_000);
    await sleep(4_000);
    await command("lazzprobe version", `F-ondisable-probe-${Date.now()}`, 30_000);
    await command("lazz modules reload lazzpvp", `F-ondisable-reload-${Date.now()}`, 90_000);
    await sleep(4_000);
    installKinds("v2");
    await command("lazz modules update lazzpvp", `F-ondisable-restore-${Date.now()}`, 90_000);
    await sleep(4_000);
    await command("lazzprobe version", `F-ondisable-restored-${Date.now()}`, 30_000);

    // Concurrent reload requests: first wins, second must be rejected.
    await sleep(3_000);
    send("lazz modules reload lazzpvp");
    await sleep(100);
    send("lazz modules reload lazzpvp");
    await sleep(8_000);
    await command("lazzprobe version", `F-concurrent-${Date.now()}`, 30_000);

    // Quiesce timeout: hold a lease for 20s, reload must reject (15s default)
    await command("lazzprobe hold", `F-hold-${Date.now()}`, 30_000);
    await command("lazz modules reload lazzpvp", `F-quiesce-${Date.now()}`, 60_000);
    await sleep(20_000);
    await command("lazzprobe version", `F-quiesce-after-${Date.now()}`, 30_000);

    // State restore failure: marker file is checked by the probe module
    writeFileSync(join(serverDir, "plugins", "LazzEngine", "probe-restore-fail"), "1");
    await command("lazz modules reload lazzpvp", `F-restore-${Date.now()}`, 90_000);
    await sleep(5_000);
    await command("lazzprobe counter", `F-restore-probe-${Date.now()}`, 30_000);
    try { unlinkSync(join(serverDir, "plugins", "LazzEngine", "probe-restore-fail")); } catch {}

    await command("lazz modules health", `F-health-${Date.now()}`, 30_000);
    await command("lazz diagnostics status", `F-diag-status-${Date.now()}`, 30_000);
    await command("lazz diagnostics list ERROR", `F-diag-list-${Date.now()}`, 30_000);
    await metricSnapshot("failures-after");
  }

  if (scenario === "reentrant") {
    const marker = join(serverDir, "plugins", "LazzEngine", "probe-reentrant");
    writeFileSync(marker, "1");
    const start = output.length;
    await command("lazz modules reload lazzpvp", `R-${Date.now()}`, 90_000);
    await sleep(2_000);
    const evidence = output.slice(start);
    try { unlinkSync(marker); } catch {}

    if (!evidence.includes("PROBE_REENTRANT_CALLBACK_ATTEMPTED") ||
        !/(already being processed|já está em processamento)/i.test(evidence)) {
      throw new Error("reentrant lifecycle request from onDisable was not rejected during the active transaction");
    }
    logStream.write("PAPER_CALLBACK_REENTRANT_MUTATION_REJECTED=true\n");
    await command("lazzprobe version", `R-probe-${Date.now()}`, 30_000);
    await command("lazz modules health", `R-health-${Date.now()}`, 30_000);
  }

  if (scenario === "persistence") {
    await command("lazzpersist add tx1 10", `P-1-${Date.now()}`, 30_000);
    await command("lazzpersist add tx2 5", `P-2-${Date.now()}`, 30_000);
    await command("lazzpersist add tx1 10", `P-3-${Date.now()}`, 30_000);
    await command("lazzpersist fail tx3 99", `P-4-${Date.now()}`, 30_000);
    await command("lazzpersist verify", `P-5-${Date.now()}`, 30_000);
    await command("lazz modules reload lazzpersist", `P-6-${Date.now()}`, 90_000);
    await sleep(3_000);
    await command("lazzpersist verify", `P-7-${Date.now()}`, 30_000);
    await command("lazz modules diagnose lazzpersist", `P-8-${Date.now()}`, 30_000);
  }

  if (scenario === "statepolicy") {
    const dataDir = join(serverDir, "plugins", "LazzEngine");
    const exportFail = join(dataDir, "apisample-export-fail");
    const strict = join(dataDir, "apisample-strict");
    const restoreFail = join(dataDir, "apisample-restore-fail");

    // BEST_EFFORT (default): export failure is logged and the reload continues.
    writeFileSync(exportFail, "1");
    await command("lazz modules reload lazzapisample", `SP-best-${Date.now()}`, 90_000);
    await sleep(3_000);
    await command("lazzapisample", `SP-best-cmd-${Date.now()}`, 30_000);
    await command("lazz modules diagnose lazzapisample", `SP-best-diag-${Date.now()}`, 30_000);
    try { unlinkSync(exportFail); } catch {}

    // STRICT: export failure aborts before unload; the old generation must stay healthy.
    writeFileSync(exportFail, "1");
    writeFileSync(strict, "1");
    await command("lazz modules reload lazzapisample", `SP-strict-${Date.now()}`, 90_000);
    await sleep(3_000);
    await command("lazzapisample", `SP-strict-cmd-${Date.now()}`, 30_000);
    await command("lazz modules diagnose lazzapisample", `SP-strict-diag-${Date.now()}`, 30_000);
    try { unlinkSync(exportFail); unlinkSync(strict); } catch {}

    // STRICT restore failure: export succeeds, restore fails on the new generation, and
    // rollback must bring the previous jar back and restore the snapshot once.
    writeFileSync(strict, "1");
    writeFileSync(restoreFail, "1");
    await command("lazz modules reload lazzapisample", `SP-restore-${Date.now()}`, 120_000);
    await sleep(5_000);
    await command("lazzapisample", `SP-restore-cmd-${Date.now()}`, 30_000);
    await command("lazz modules diagnose lazzapisample", `SP-restore-diag-${Date.now()}`, 30_000);
    try { unlinkSync(exportFail); unlinkSync(strict); unlinkSync(restoreFail); } catch {}

    // Recovery: a normal reload must succeed after the markers are removed.
    await command("lazz modules reload lazzapisample", `SP-recover-${Date.now()}`, 90_000);
    await sleep(3_000);
    await command("lazz modules health", `SP-health-${Date.now()}`, 30_000);
    await command("lazz modules diagnose lazzapisample", `SP-recover-diag-${Date.now()}`, 30_000);

    // Operational-state preservation: reload a loaded-but-disabled dependent and
    // reload its provider while that dependent stays disabled.
    await command("lazz modules disable lazzoptional", `SP-disabled-${Date.now()}`, 60_000);
    await sleep(2_000);
    await command("lazz modules reload lazzoptional", `SP-disabled-reload-${Date.now()}`, 90_000);
    await sleep(2_000);
    await command("lazz modules diagnose lazzoptional", `SP-disabled-diag-${Date.now()}`, 30_000);
    await command("lazz modules reload lazzpvp", `SP-inactive-dependent-${Date.now()}`, 90_000);
    await sleep(3_000);
    await command("lazz modules diagnose lazzoptional", `SP-dependent-diag-${Date.now()}`, 30_000);
    await command("lazz modules enable lazzoptional", `SP-reenable-${Date.now()}`, 60_000);
    await sleep(2_000);

    // A reload of an unloaded module must not implicitly load or enable it.
    await command("lazz modules unload lazzoptional", `SP-unloaded-${Date.now()}`, 60_000);
    await sleep(2_000);
    await command("lazz modules reload lazzoptional", `SP-unloaded-reload-${Date.now()}`, 90_000);
    await sleep(2_000);
    await command("lazz modules diagnose lazzoptional", `SP-unloaded-diag-${Date.now()}`, 30_000);
    await command("lazz modules load lazzoptional", `SP-load-after-unloaded-${Date.now()}`, 60_000);
    await sleep(2_000);
    await command("lazz modules diagnose lazzoptional", `SP-loaded-disabled-diag-${Date.now()}`, 30_000);
  }

  if (scenario === "activity") {
    // Populate the world (force-loaded chunks + tagged entities) and exercise commands.
    await command("lazzprobe activity", `ACT-1-${Date.now()}`, 30_000);
    await sleep(1_500);
    await command("lazzprobe activity-status", `ACT-1s-${Date.now()}`, 30_000);
    await metricSnapshot("activity-before");

    // Reload the API provider while chunks/entities are active. The probe is a dependent;
    // unload must close its tracked activity resource (entities + chunk tickets).
    await command("lazz modules reload lazzpvp", `ACT-2-${Date.now()}`, 120_000);
    await sleep(4_000);

    await command("lazzprobe activity-status", `ACT-3-${Date.now()}`, 30_000);
    await command("lazzprobe identity", `ACT-4-${Date.now()}`, 30_000);
    await metricSnapshot("activity-after");

    // The reloaded module must be able to recreate the same activity and command surface.
    await command("lazzprobe activity", `ACT-5-${Date.now()}`, 30_000);
    await sleep(1_500);
    await command("lazzprobe activity-status", `ACT-6-${Date.now()}`, 30_000);
    await command("lazzprobe activity-cleanup", `ACT-7-${Date.now()}`, 30_000);
    await command("lazz modules health", `ACT-H-${Date.now()}`, 30_000);
    await command("lazz modules diagnose lazzprobe", `ACT-D-${Date.now()}`, 30_000);
  }

  if (scenario === "discord") {
    await command("lazzapitest error", `DC-1-${Date.now()}`, 30_000);
    await sleep(3_000);
    const first = discordRequests.length;
    await command("lazzapitest error", `DC-2-${Date.now()}`, 30_000);
    await sleep(2_000);
    const second = discordRequests.length;
    const updatesFirst = discordUpdates.length;
    await sleep(15_000);
    await command("lazzapitest error", `DC-3-${Date.now()}`, 30_000);
    await sleep(3_000);
    const updatesSecond = discordUpdates.length;
    await command("lazz diagnostics discord status", `DC-status-${Date.now()}`, 30_000);
    await command("lazz diagnostics discord test", `DC-test-${Date.now()}`, 30_000);
    await sleep(2_000);
    logStream.write(
      `DISCORD first=${first} second=${second} updatesFirst=${updatesFirst} ` +
        `updatesSecond=${updatesSecond} posts=${discordRequests.length} ` +
        `patches=${discordUpdates.length}\n`
    );
    await new Promise((resolve) => discordMock.close(resolve));
  }

  if (scenario === "diagnostics") {
    await command("lazzapitest warning", `DG-w-${Date.now()}`, 30_000);
    await command("lazzapitest error", `DG-e-${Date.now()}`, 30_000);
    await command("lazzapitest critical", `DG-c-${Date.now()}`, 30_000);
    await command("lazzapitest repeat", `DG-r-${Date.now()}`, 60_000);
    await command("lazzapitest fail", `DG-f-${Date.now()}`, 30_000);
    await command("lazzapitest taskfail", `DG-tf-${Date.now()}`, 30_000);
    await command("lazzapitest health", `DG-h-${Date.now()}`, 30_000);

    // Health check interval is 30s; wait for at least one DEGRADED evaluation.
    await sleep(35_000);
    await command("lazzapitest recover", `DG-rec-${Date.now()}`, 30_000);
    await sleep(2_000);

    await command("lazz diagnostics status", `DG-status-${Date.now()}`, 30_000);
    await command("lazz diagnostics list", `DG-list-${Date.now()}`, 30_000);
    await command("lazz diagnostics list ERROR", `DG-list-error-${Date.now()}`, 30_000);
    await command("lazz diagnostics view LZ-000003", `DG-view-${Date.now()}`, 30_000);
    await command("lazz diagnostics acknowledge LZ-000001", `DG-ack-${Date.now()}`, 30_000);
    await command("lazz diagnostics investigate LZ-000002", `DG-inv-${Date.now()}`, 30_000);
    await command("lazz diagnostics resolve LZ-000002", `DG-res-${Date.now()}`, 30_000);
    await command("lazz diagnostics suppress LZ-000005 1", `DG-sup-${Date.now()}`, 30_000);
    await command("lazz diagnostics export LZ-000003", `DG-exp-${Date.now()}`, 30_000);
    await command("lazz diagnostics discord status", `DG-discord-${Date.now()}`, 30_000);
    await command("lazz diagnostics discord test", `DG-discord-test-${Date.now()}`, 30_000);
    await command("lazz diagnostics reload", `DG-reload-${Date.now()}`, 30_000);
    await command("lazz modules health", `DG-health-${Date.now()}`, 30_000);
    await command("lazz modules diagnose lazzapisample", `DG-diag-${Date.now()}`, 30_000);
    await metricSnapshot("diagnostics");
  }

  if (scenario === "rollbackfail") {
    const backupRoot = join(serverDir, "plugins", "LazzEngine", "module-backups", "lazzpvp");
    rmSync(backupRoot, { recursive: true, force: true });
    installKinds("badEnable");

    let corrupted = false;
    const watcher = setInterval(() => {
      try {
        const files = readdirSync(backupRoot)
          .filter((name) => name.endsWith(".jar"))
          .map((name) => ({ name, time: statSync(join(backupRoot, name)).mtimeMs }))
          .sort((a, b) => b.time - a.time);

        if (files.length > 0 && !corrupted) {
          corrupted = true;
          writeFileSync(join(backupRoot, files[0].name), "corrupted backup");
        }
      } catch {}
    }, 25);

    await command("lazz modules update lazzpvp", `RF-corrupt-${Date.now()}`, 120_000);
    clearInterval(watcher);
    await sleep(5_000);
    await command("lazzprobe version", `RF-probe-${Date.now()}`, 30_000);
    await command("lazz modules health", `RF-health-${Date.now()}`, 30_000);
    logStream.write(`HASH rollbackfail-current=${sha256(moduleJar("lazzpvp"))}\n`);
    await command("lazz modules diagnose lazzpvp", `RF-diag-${Date.now()}`, 30_000);

    // A FAILED target cannot be reported as successfully reloaded when it remains
    // absent from the runtime maps. The result must direct recovery through load or update.
    const failedReloadStart = output.length;
    await command("lazz modules reload lazzpvp", `RF-failed-reload-${Date.now()}`, 90_000);
    await sleep(2_000);
    await command("lazz modules diagnose lazzpvp", `RF-failed-reload-diag-${Date.now()}`, 30_000);
    const failedReloadEvidence = output.slice(failedReloadStart);
    if (!failedReloadEvidence.includes("State: FAILED") || !failedReloadEvidence.includes("Last reload: REJECTED")) {
      throw new Error("reload of FAILED module changed state or was not recorded as rejected");
    }
    logStream.write("FAILED_STATE_RELOAD_PRESERVED=true\n");
  }

  if (scenario === "cycles") {
    const count = cycles || 10;
    const checkpoint = count >= 1000 ? 100 : 10;
    for (let i = 1; i <= count; i++) {
      const restoredBefore = countMatches("PROBE state restored");
      send("lazz modules reload lazzpvp");
      await waitForCount("PROBE state restored", restoredBefore + 1, 60_000);
      if (i % checkpoint === 0) {
        logStream.write(`CYCLE ${i}\n`);
        await command("lazzprobe version", `CY-${i}-${Date.now()}`, 30_000);
        await metricSnapshot(`cycle-${i}`);
        // Diagnostic full GC only for retention inspection, never as a production remedy.
        logStream.write(`JCMD gc:\n${await jcmd(["GC.run"])}\n`);
        await sleep(500);
        logStream.write(`JCMD heap:\n${await jcmd(["GC.heap_info"])}\n`);
        logStream.write(`JCMD classloaders:\n${await jcmd(["VM.classloader_stats"])}\n`);
        logStream.write(`JCMD threads:\n${await jcmd(["Thread.print"])}\n`);
        logStream.write(`JCMD histogram:\n${await jcmd(["GC.class_histogram"])}\n`);
      }
    }
  }

  await command("lazz modules health", `FINAL-${Date.now()}`, 30_000);
  await metricSnapshot("final");
  await stop();
  console.log(`LOG ${logPath}`);
} catch (error) {
  console.error(`SCENARIO FAILED: ${error.stack || error}`);
  logStream.write(`SCENARIO FAILED: ${error.stack || error}\n`);
  try { await stop(); } catch {}
  process.exitCode = 1;
}
