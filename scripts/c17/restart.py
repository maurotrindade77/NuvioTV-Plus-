"""Android TV lab only. Keep allowlisted facts, never a dump of logcat or exit-info."""
import datetime as dt
import json
import re
import subprocess
import sys
import time
from pathlib import Path

APP = 'com.nuviodebug.com'
RUNNER = 'androidx.test.runner.AndroidJUnitRunner'
# ApplicationExitInfo constants. UNKNOWN and test-initiated stops are not causes.
REASONS = {1:'EXIT_SELF', 2:'SIGNALED', 3:'LOW_MEMORY', 4:'CRASH', 5:'CRASH_NATIVE',
           6:'ANR', 7:'INITIALIZATION_FAILURE', 8:'PERMISSION_CHANGE', 9:'EXCESSIVE_RESOURCE_USAGE',
           12:'DEPENDENCY_DIED', 13:'OTHER', 14:'FREEZER', 15:'PACKAGE_STATE_CHANGE', 16:'PACKAGE_UPDATED'}


def shell(command, timeout=6):
    try:
        result = subprocess.run([*ADB, 'shell', command], capture_output=True, timeout=timeout)
        return result.stdout.decode(errors='replace').strip() if not result.returncode else ''
    except subprocess.TimeoutExpired:
        return ''


def ready_sample(read, old, package):
    boot = read('cat /proc/sys/kernel/random/boot_id')
    if not re.fullmatch('[a-f0-9-]{36}', boot) or boot == old or read('getprop sys.boot_completed') != '1':
        return 'boot', None
    user = read('am get-current-user')
    if not user.isdecimal():
        return 'user', None
    state = read('am get-started-user-state ' + user)
    if state != 'RUNNING_UNLOCKED':
        if 'LOCKED' in state or read('cmd user is-user-unlocked ' + user) != 'true':
            return 'locked_or_unknown', None
    for p in (APP, package):
        if not read('pm path --user ' + user + ' ' + p).startswith('package:'):
            return 'package', None
    if 'instrumentation:' + package + '/' + RUNNER + ' ' not in read('pm list instrumentation ' + APP):
        return 'runner', None
    return 'ready', (boot, user)


def wait_broadcasts(read):
    # On API 36 a completed boot does not imply boot broadcasts have drained.
    # Keep raw command output on the device side of the evidence filter.
    result = read('cmd activity wait-for-broadcast-idle', 60)
    return result.splitlines()[-1:] == ['All broadcast queues are idle!']


def wait_ready(out, old, package):
    entered = time.monotonic()
    idle = wait_broadcasts(shell)
    (out/'broadcasts.json').write_text(json.dumps(dict(
        idle=idle, elapsed_ms=round((time.monotonic()-entered)*1000)))+'\n')
    if not idle:
        raise SystemExit('Android TV broadcast queues did not confirm idle after reboot')
    # Re-check the user, both packages and the runner after waiting. The stability
    # interval starts here, independently of how long the system queue took.
    begin = time.monotonic()
    deadline = begin + 60
    previous = None
    def bounded(cmd):
        return shell(cmd, min(6, max(.1, deadline - time.monotonic())))
    while time.monotonic() < deadline:
        phase, sample = ready_sample(bounded, old, package)
        elapsed = time.monotonic() - begin
        with (out/'readiness.tsv').open('a') as f:
            print(round(elapsed*1000), phase, sample[1] if sample else '-', sep='\t', file=f)
        if sample and previous == sample and 6 <= elapsed <= 60:
            return
        previous = sample
        time.sleep(1)
    raise SystemExit('Android TV did not confirm a stable unlocked user, packages and instrumentation')


def events(raw):
    # Device epoch time, PID and tag. Only keep the process under test.
    found = []
    for line in raw.splitlines():
        m = re.match(r'\s*(\d+\.\d+)\s+(\d+)\s+\d+\s+[A-Z]\s+(\w+)\s*:\s*(.*)',line)
        if not m:
            continue
        stamp, pid, tag, body = m.groups()
        if tag == 'C38Boot' and body in ('STOP','START','END','ATTACH','APP','LISTENER','TEST'):
            event = body
        elif tag in ('am_proc_start','am_proc_bound','am_proc_died','am_kill','am_crash','am_anr','am_low_memory'):
            cols = body.strip('[]').split(',')
            if APP not in cols or len(cols)<3 or not cols[1].isdecimal():
                continue
            pid, event = cols[1], tag
        else:
            continue
        found.append((round(float(stamp)*1000), int(pid), event))
    return found


def classify(history, dump, zone, same_boot, details=None):
    starts = [t for t,_,event in history if event=='START']
    ends = [t for t,_,event in history if event=='END']
    if not same_boot or len(starts)!=1 or len(ends)!=1 or starts[0]>=ends[0]:
        return 'UNRESOLVED'
    pids = {pid for t,pid,event in history if starts[0]<=t<=ends[0] and
            event in ('am_proc_start','ATTACH','APP','LISTENER','TEST')}
    if len(pids)!=1 or not re.fullmatch('[+-][0-9]{4}',zone):
        return 'UNRESOLVED'
    pid = pids.pop()
    matches = []
    for entry in re.split('ApplicationExitInfo ',dump)[1:]:
        info = re.search(r'timestamp=([0-9:. -]+) pid=(\d+) .*?\n\s*process=(\S+) reason=(\d+) ',entry)
        if not info or int(info[2])!=pid or info[3]!=APP:
            continue
        try:
            timestamp = dt.datetime.strptime(info[1]+zone,'%Y-%m-%d %H:%M:%S.%f%z')
        except ValueError:
            continue
        code = int(info[4])
        if starts[0]<=round(timestamp.timestamp()*1000)<=ends[0] and code in REASONS:
            meta = re.search(r' subreason=(\d+) [^\n]*? status=(-?\d+)\b',entry)
            matches.append((REASONS[code], meta))
    if len(matches)!=1:
        return 'UNRESOLVED'
    cause, meta = matches[0]
    if details is not None and meta:
        details.update(subreason=int(meta[1]), status=int(meta[2]))
    return cause


def collect(out, expected, status):
    tags = 'C38Boot:I am_proc_start:I am_proc_bound:I am_proc_died:I am_kill:I am_crash:I am_anr:I'
    history = events(shell('logcat -b main -b events -d -v epoch -s '+tags,12))
    same = shell('cat /proc/sys/kernel/random/boot_id') == expected and bool(expected)
    msg = (out/'instrument.txt').read_text(errors='replace')
    passed = status==0 and 'OK (1 test)' in msg and 'INSTRUMENTATION_CODE: -1' in msg
    details = {}
    cause = 'NONE' if passed else classify(history, shell('dumpsys activity exit-info '+APP,12),shell('date +%z'),same,details)
    info = dict(same_boot=same, adb_status=status, events_ms_pid=history,
                announced='INSTRUMENTATION_STATUS_CODE: 1' in msg, passed=passed, exit_reason=cause, exit_details=details)
    (out/'restart.json').write_text(json.dumps(info,indent=2)+'\n')
    if not passed or not same:
        raise SystemExit('Restart failed. See filtered restart.json and instrument.txt')


if __name__=='__main__':
    mode, folder, arg, package, *ADB = sys.argv[1:]
    if mode=='ready':
        wait_ready(Path(folder),arg,package)
    elif mode=='collect':
        collect(Path(folder),arg,int(package))
    else:
        raise SystemExit('Unknown stage')
