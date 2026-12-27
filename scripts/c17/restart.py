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


def confirm_idle(out):
    entered = time.monotonic()
    idle = wait_broadcasts(shell)
    (out/'broadcasts.json').write_text(json.dumps(dict(
        idle=idle, elapsed_ms=round((time.monotonic()-entered)*1000)))+'\n')
    if not idle:
        raise SystemExit('Android TV broadcast queues did not confirm idle')


def wait_ready(out, old, package):
    confirm_idle(out)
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


def log_lines(raw):
    for line in raw.splitlines():
        m = re.match(r'\s*(\d+\.\d+)\s+(\d+)\s+\d+\s+[A-Z]\s+(\w+)\s*:\s*(.*)',line)
        if not m:
            continue
        stamp, pid, tag, body = m.groups()
        yield round(float(stamp)*1000), int(pid), tag, body


def events(raw):
    found = []
    for stamp, pid, tag, body in log_lines(raw):
        if tag == 'C38Boot' and body in ('STOP','START','END','ATTACH','CREATE','BUDGET','APP','LISTENER','TEST'):
            event = body
        elif tag in ('am_proc_start','am_proc_bound','am_proc_died','am_kill','am_crash','am_anr'):
            cols = body.strip('[]').split(',')
            package_col = 3 if tag == 'am_proc_start' else 2
            if len(cols) <= package_col or cols[package_col] != APP or not cols[1].isdecimal():
                continue
            # am_crash can contain the reporting process or user (even zero)
            # on API 36. It cannot identify the victim of a native crash.
            pid, event = int(cols[1]), tag
        else:
            continue
        found.append((stamp, pid, event))
    return found


def process_window(history, same_boot):
    starts = [t for t,_,event in history if event=='START']
    ends = [t for t,_,event in history if event=='END']
    if not same_boot or len(starts)!=1 or len(ends)!=1 or starts[0]>=ends[0]:
        return None
    pids = {pid for t,pid,event in history if starts[0]<=t<=ends[0] and
            event in ('am_proc_start','ATTACH','APP','LISTENER','TEST')}
    if len(pids) != 1 or 0 in pids:
        return None
    return starts[0], ends[0], pids.pop()


def classify(history, dump, zone, same_boot, details=None):
    window = process_window(history, same_boot)
    if not window or not re.fullmatch('[+-][0-9]{4}',zone):
        return 'UNRESOLVED'
    start, end, pid = window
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
        if start<=round(timestamp.timestamp()*1000)<=end and code in REASONS:
            meta = re.search(r' subreason=(\d+) [^\n]*? status=(-?\d+)\b',entry)
            matches.append((REASONS[code], meta))
    if len(matches)!=1:
        return 'UNRESOLVED'
    cause, meta = matches[0]
    if details is not None and meta:
        details.update(subreason=int(meta[1]), status=int(meta[2]))
    return cause


def anr_category(reason):
    # Allowlist Android diagnostics. Never retain the intent or the reason text.
    if reason.startswith('Process ') and reason.endswith(' failed to complete startup'):
        return 'STARTUP'
    for prefix, category in [('Broadcast of ', 'BROADCAST'), ('Input dispatching timed out', 'INPUT'),
                             ('executing service ', 'SERVICE'), ('ContentProvider not responding', 'PROVIDER')]:
        if reason.startswith(prefix):
            return category
    return 'OTHER'


def incidents(history, raw, crash, same_boot):
    """Symptoms only. Exit attribution still comes from ApplicationExitInfo."""
    window = process_window(history, same_boot)
    if not window:
        return {}
    start, end, pid = window
    result = {}
    extension = re.compile(r'Extending process start timeout by (\d{1,8})ms for ProcessRecord\{'
                           rf'[0-9a-f]+ {pid}:{re.escape(APP)}/[^}}]+\}}')
    for t, _, tag, body in log_lines(raw):
        if not start <= t <= end:
            continue
        if tag == 'ActivityManager':
            match = extension.fullmatch(body)
            if match:
                result.setdefault('startup_extensions', []).append(dict(ms=t-start, extra_ms=int(match[1])))
        if tag != 'am_anr':
            continue
        cols = body.strip('[]').split(',', 4)
        if len(cols) == 5 and cols[1:3] == [str(pid), APP]:
            result.setdefault('anr', []).append(dict(ms=t-start, category=anr_category(cols[4])))

    # DEBUG is written by crash_dump, whose PID differs from the app's.
    # Require a unique tombstone header for this app and the instrumented PID.
    reports = []
    active = {}
    for t, writer, tag, body in log_lines(crash):
        if tag != 'DEBUG' or not start <= t <= end:
            continue
        if body.startswith(('*** ***', 'pid:')):
            active.pop(writer, None)
            if re.fullmatch(rf'pid:\s*{pid},\s*tid:\s*\d+,.*>>> {re.escape(APP)} <<<', body):
                report = dict(ms=t-start, modules=[])
                reports.append(report)
                active[writer] = report
            continue
        report = active.get(writer)
        if report is None:
            continue
        signal = re.match(r'signal (\d{1,2}) \(SIG[A-Z]+\), code (-?\d{1,10})\b', body)
        if signal:
            report.update(signal=int(signal[1]), code=int(signal[2]))
        frame = re.match(r'#\d+\s+pc\s+[0-9a-fA-F]+\s+(\S+)', body)
        if frame and len(report['modules']) < 8:
            module = frame[1].split('/')[-1]
            known = {'libc.so','libart.so','libandroid_runtime.so','libbinder.so',
                     'libc++.so','libutils.so','libhwui.so','libmedia.so','liblog.so'}
            report['modules'].append(module if module in known else 'OTHER')
    if len(reports) == 1 and 'signal' in reports[0]:
        result['native'] = reports[0]
    return result


def collect(out, expected, status):
    tags = 'C38Boot:I am_proc_start:I am_proc_bound:I am_proc_died:I am_kill:I am_crash:I am_anr:I'
    raw = shell('logcat -b main -b events -b system -d -v epoch -s '+tags+' ActivityManager:I',12)
    history = events(raw)
    same = shell('cat /proc/sys/kernel/random/boot_id') == expected and bool(expected)
    msg = (out/'instrument.txt').read_text(errors='replace')
    passed = status==0 and 'OK (1 test)' in msg and 'INSTRUMENTATION_CODE: -1' in msg
    details = {}
    cause = 'NONE' if passed else classify(history, shell('dumpsys activity exit-info '+APP,12),shell('date +%z'),same,details)
    crash = '' if passed else shell('logcat -b crash -d -v epoch -s DEBUG:F', 10)
    multiplier = shell('getprop ro.hw_timeout_multiplier')
    info = dict(incidents=incidents(history, raw, crash, same),
                hw_timeout_multiplier=int(multiplier) if re.fullmatch('[1-9][0-9]{0,3}', multiplier) else None,
                same_boot=same, adb_status=status, events_ms_pid=history,
                announced='INSTRUMENTATION_STATUS_CODE: 1' in msg, passed=passed, exit_reason=cause, exit_details=details)
    (out/'restart.json').write_text(json.dumps(info,indent=2)+'\n')
    if not passed or not same:
        raise SystemExit('Instrumentation failed. See filtered restart.json and instrument.txt')


if __name__=='__main__':
    mode, folder, *args = sys.argv[1:]
    if mode == 'idle':
        ADB = args
        confirm_idle(Path(folder))
        sys.exit(0)
    arg, package, *ADB = args
    if mode=='ready':
        wait_ready(Path(folder),arg,package)
    elif mode=='collect':
        collect(Path(folder),arg,int(package))
    else:
        raise SystemExit('Unknown stage')
