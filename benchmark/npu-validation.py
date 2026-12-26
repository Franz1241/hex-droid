#!/usr/bin/env python3
"""Staged synthetic dictation in the debug app. See npu-validation.md before use."""
import argparse
import datetime as dt
import fcntl
from pathlib import Path
import re
import subprocess as sp
import threading
import time

PKG = 'com.hex.droid'
MODELS = ('small', 'large-v3-turbo', 'large-v3')
STAGES = ('load', 'check', 'decode', 'long', 'cycles', 'switches', 'mic')
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--serial', required=True)
parser.add_argument('--model', choices=MODELS, default='small')
parser.add_argument('--through', choices=STAGES, default='decode')
parser.add_argument('--allow', action='append', choices=MODELS[1:], default=[],
                    help='only after explicit approval for this model and time')
parser.add_argument('--live-mic', action='store_true', help='only with consent to show the Hex microphone test window')
parser.add_argument('--fault', action='store_true', help='separate Standard worker death test')
parser.add_argument('--out', type=Path, default=Path('/tmp/hex-npu-work'))
args = parser.parse_args()
if args.model not in ['small', *args.allow]:
    parser.error('explicit approval required for each large model')
if args.through in ('switches', 'mic') and args.model == MODELS[2] and MODELS[1] not in args.allow:
    parser.error('switches require separately authorized High')
if args.through == 'mic' and not args.live_mic:
    parser.error('the final stage requires --live-mic')
if args.fault and (args.model != 'small' or args.through != 'decode'):
    parser.error('fault injection is a standalone Standard stage')

args.out.mkdir(parents=True, exist_ok=True)
lock = Path('/tmp/hex-npu-validation.lock').open('a')
fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
adb = ['adb', '-s', args.serial]
stamp = dt.datetime.now().strftime('%Y%m%d-%H%M%S')
log = (args.out / (stamp + '.log')).open('x', buffering=1)
report = Path(__file__).with_suffix('.md').open('a', buffering=1)
report.write(f'\n### {stamp} · {args.model} · {"fault" if args.fault else args.through}\n\n')
events = []
anomaly = threading.Event()
scores, sizes = {}, {}
peak_bat = peak_skin = peak_ap = peak_level = 0
boot = None
stream = None


def note(message):
    message = dt.datetime.now().isoformat(timespec="milliseconds") + ' ' + message
    print(message, flush=True)
    print(f'- {message}', file=report)


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def shell(command):
    if stream is not None:
        require(stream.poll() is None, 'logcat disconnected')
        require(not anomaly.is_set(), 'driver or subsystem anomaly')
    return sp.check_output(adb + ['shell', command], timeout=12, text=True).strip()


def readlog():
    # All log buffers, retaining only the test tags and driver events. Never persist unrelated app logs.
    for line in stream.stdout:
        if re.search(r"\badbd\s*:|SUBSYSTEM=sec\b", line):  # shell command echoes contain our own alarm patterns
            continue
        if re.search(r'\bHex(Fixture|Npu)\s*:', line):
            if re.search(r'\b[EF] HexNpu|mmap failed|power mode: (?!low_balanced)', line):
                anomaly.set()
            events.append(line)
        elif re.search(r'(?i)cdsp|fastrpc|adsprpc|remoteproc|smmu|subsys|\bSSR\b|\bPDR\b', line):
            # These four startup probes recur on *every* successful S24 session.
            if re.search(r' [EF] .*:npu:', line) and not re.search(
                    r'Error 0xd: open_shell failed for domain 3|Error 0x80000414: remote_handle64_invoke failed .*method 3 on domain 3|Unable to add watcher for folder /vendor/lib', line):
                anomaly.set()
            if re.search(r'(?i)fatal|restart|panic|watchdog|page fault|\bSSR\b|\bPDR\b|remote process (died|crash)', line):
                anomaly.set()
        else:
            continue
        log.write(line)


def dropbox():
    return shell("dumpsys dropbox | grep -Ei 'SYSTEM_LAST_KMSG|SUBSYSTEM|cdsp|FATAL|SYSTEM_SERVER_WATCHDOG|SYSTEM_TOMBSTONE' || true")


def sample(measure=False, waiting=False):
    global peak_bat, peak_skin, peak_ap, peak_level
    status = shell("""cat /proc/sys/kernel/random/boot_id
dumpsys thermalservice | sed -n '/Thermal Status:/p;/Current temperatures/,/Current cooling/p'
dumpsys battery | grep '^  temperature:'
echo ime=$(pidof com.hex.droid) worker=$(pidof com.hex.droid:npu)""")
    require(status.splitlines()[0] == boot, 'phone restarted')
    level = int(re.search(r'Thermal Status: (\d+)', status)[1])
    temps = {name: float(value) for value, name in re.findall(r'mValue=([\d.]+), .*?mName=(\w+),', status)}
    bat = max(temps['BAT'], int(re.search(r'temperature: (\d+)', status)[1]) / 10.)
    peak_bat, peak_skin = max(bat, peak_bat), max(temps['SKIN'], peak_skin)
    peak_ap, peak_level = max(temps['AP'], peak_ap), max(level, peak_level)
    ime, worker = re.fullmatch(r'ime=(\d*) worker=(\d*)', status.splitlines()[-1]).groups()
    print(time.time(), level, bat, temps['SKIN'], temps['AP'], ime, worker, file=log)
    if level >= 2 or bat > 40:
        if waiting and not worker:
            return None
        if worker:
            shell(f'am broadcast --receiver-foreground -n {PKG}/.DictationFixture --es stage stop')
        raise RuntimeError('thermal stop, allow the phone to cool')
    # Leave room for a large model to finish without hitting the battery limit.
    if waiting and not worker and args.model != 'small' and bat > 39.0:
        return None
    if measure and ime:
        # Only read numeric rollups and DMA sizes of the two test processes.
        stats = shell(f"""for p in {ime} {worker}; do
echo pid=$p
run-as {PKG} cat /proc/$p/smaps_rollup 2>/dev/null | grep -E '^(Pss|Rss):'
run-as {PKG} sh -c "grep -h -E '^(ino|size|exp_name):' /proc/$p/fdinfo/* 2>/dev/null" |
awk '/^ino:/{{i=$2}} /^size:/{{s=$2}} /^exp_name:/ && $2=="system" && !seen[i]++ {{sum+=s}} END{{print "dma=" sum+0}}'
done""")
        print(stats, file=log)
        if not worker:
            require("dma=0" in stats, "client retains shared buffers")
    return worker


def wait_exit(timeout):
    end = time.monotonic() + timeout
    while sample():
        require(time.monotonic() < end, 'worker outlived its deadline')
        time.sleep(.6)
    sample(True)
    note('Worker exited. No worker PID remains.')


def gate(mic=False):
    notified = False
    while True:
        state = shell("""dumpsys input_method | grep -oE 'mInputShown=(true|false)'
dumpsys power | grep -E 'PARTIAL_WAKE_LOCK.*AudioIn' >/dev/null && echo recording
dumpsys audio | sed -n '/^## RecordActivityMonitor/,/^###/p' | grep -Ei 'active[?:= ]+true|session:' >/dev/null && echo recording
dumpsys power | grep 'mWakefulness=Awake' >/dev/null && echo awake
dumpsys window policy | grep -E '(^| )showing=true' >/dev/null && echo locked
dumpsys package com.hex.droid | grep -E '^    flags=|lastUpdateTime|android.permission.RECORD_AUDIO: granted'""")
        require('DEBUGGABLE' in state and build in state, 'test app changed')
        require(dropbox() == crashes, 'new crash record')
        if mic:
            require('android.permission.RECORD_AUDIO: granted=true' in state, 'no microphone permission')
        worker = sample(waiting=True)
        if (worker is not None and 'mInputShown=false' in state and 'recording' not in state and
                (not mic or ('awake' in state and 'locked' not in state))):
            return worker
        if not notified:
            note('Paused before dispatch for cooldown, keyboard, microphone or lock screen.')
            notified = True
        time.sleep(5)


def request(stage, model, label='', switch=False, fault=False, trim=True):
    old = gate(stage == 'mic')
    require(bool(old) == switch, 'unexpected worker before request')
    start = len(events)
    run = time.time_ns() // 1000000
    flag = {MODELS[1]: 'ValidateHigh', MODELS[2]: 'ValidateMaximum'}.get(model)
    if fault:
        flag = 'WorkerDies'
    action = f' --es npu {flag}' if flag and stage != 'tiny' else ''
    note(f'START {model} {stage} {label} run {run}')
    command = (f'am start -n {PKG}/.MicrophoneFixture' if stage == 'mic'
               else f'am broadcast --receiver-foreground -n {PKG}/.DictationFixture')
    response = shell(f'{command} --el run {run} --es stage {stage} --es model {model} --ez trim {str(trim).lower()}{action}')
    require('Broadcast completed' in response or 'Starting: Intent' in response, 'dispatch failed')
    limit = time.monotonic() + 90
    while True:
        sample(stage in ('decode', 'long', 'mic'))
        lines = events[start:]
        result = next((line.split(f'run={run} ')[-1].strip() for line in lines if f'run={run} ' in line), None)
        if result is not None:
            break
        require(time.monotonic() < limit, 'fixture timeout')
        time.sleep(.22)
    note(f'END {label} {result}')
    if stage == 'tiny':
        require(result == 'stage=tiny ok=true', 'CPU switch failed')
        wait_exit(5)
        return
    require(f'model={model} ' in result and 'ok=true' in result, 'stage failed')
    trace = ''.join(lines)
    require(trace.count('new session') == 1 and 'power mode: low_balanced' in trace, 'unexpected session count or power mode')
    steps = re.findall(r'worker=(\d+) stage=(\w+) state=(\d+) shared=(\d+)', trace)
    expected = ['load'] if stage == 'load' else ['load', 'check']
    if stage in ('decode', 'long', 'mic') and not fault:
        expected.append('decode')
    require([step for _, step, _, _ in steps] == expected, 'unexpected worker operations')
    pid = steps[0][0]
    require(pid != old and pid not in workers, 'worker reused')
    workers.add(pid)
    for current, step, state, shared in steps:
        require(current == pid and state == '1' and 0 < int(shared) <= 768 * 1048576, 'bad worker state or shared memory')
        if step != 'load':
            require(sizes.setdefault(model, shared) == shared, 'shared bytes changed')
    if stage != 'load':
        score = int(re.search(r'check=(-?\d+)', trace)[1])
        require(score >= 800 and abs(scores.setdefault(model, score) - score) <= 5, 'self-check drift')
    if fault:
        require('backend=Processor' in result, 'missing CPU recovery')
    elif stage not in ('load', 'check'):
        require('backend=Npu' in result and 'fresh=true' in result, 'unexpected backend or reuse')
        require(('audioMs=30000' if stage == 'long' else 'audioMs=10000') in result, 'wrong recording duration')
        require(0 < int(re.search(r'encoderMs=(\d+)', result)[1]) < (1000 if model == 'small' else 3000), 'slow encoder')
    if trim or stage in ('load', 'check'):
        wait_exit(5)
    else:
        require(sample(True) == pid, 'worker ended before model switch')
    require(dropbox() == crashes, 'new crash record')


def walk():
    model = args.model
    if args.fault:
        request('decode', model, fault=True)
        return
    for stage in ('load', 'check', 'decode', 'long'):
        request(stage, model)
        if args.through == stage:
            return
        time.sleep(5)
    for cycle in range(1, 21):
        request('decode', model, f'life {cycle}/20')
        time.sleep(4 if model == 'small' else 8)
    if args.through == 'cycles':
        return
    # Only previously passed models may be used in a switch. Standard changes to bundled
    # Tiny and back, so no driver work with High can occur before Standard passes.
    previous = MODELS[:MODELS.index(model)]
    request('decode', model, 'switch out', trim=False)
    if previous:
        for target in previous:
            time.sleep(4)
            request('decode', target, 'switch', switch=True, trim=False)
    else:
        request('tiny', model, 'switch', switch=True)
    time.sleep(4)
    request('decode', model, 'switch back', switch=bool(previous))
    if args.through == 'mic':
        time.sleep(6)
        request('mic', model, 'live microphone')


try:
    boot = shell('cat /proc/sys/kernel/random/boot_id')
    require(bool(re.fullmatch('[0-9a-f-]{36}', boot)), 'cannot read boot ID')
    since = shell('date +%s.%3N')
    stream = sp.Popen(adb + ['logcat', '-b', 'all', '-v', 'epoch', '-T', since],
                      stdout=sp.PIPE, text=True, errors='replace')
    threading.Thread(target=readlog, daemon=True).start()
    workers = set()
    crashes = dropbox()
    build = shell('dumpsys package com.hex.droid | grep lastUpdateTime')
    require(build.startswith('lastUpdateTime='), 'cannot identify build')
    for earlier in MODELS[:MODELS.index(args.model)]:
        passed = args.out / (earlier + '.passed')
        require(passed.exists() and passed.read_text() == boot + build, f'{earlier} did not pass this build and boot')
    walk()
    require(not anomaly.is_set(), 'driver anomaly')
    require(dropbox() == crashes, 'new crash record')
    if args.through == 'mic':
        (args.out / (args.model + '.passed')).write_text(boot + build)
    note('Passed requested stages.')
except BaseException as error:
    note(f'Stopped at {type(error).__name__}' + (f' ({error})' if isinstance(error, RuntimeError) else ''))
    raise
finally:
    if stream is not None:
        stream.terminate()
        stream.wait(timeout=4)
    note(f'Peak thermal status {peak_level}, battery {peak_bat} °C, skin {peak_skin} °C, AP {peak_ap} °C.')
