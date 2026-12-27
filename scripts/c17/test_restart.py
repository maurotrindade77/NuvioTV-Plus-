import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import restart
from restart import APP, RUNNER, classify, events, incidents, ready_sample, wait_broadcasts

OLD = '00000000-0000-0000-0000-000000000001'
NEW = '00000000-0000-0000-0000-000000000002'
TEST = APP+'.test'


class RestartTest(unittest.TestCase):
    def setUp(self):
        self.inputs = {'cat /proc/sys/kernel/random/boot_id':NEW, 'getprop sys.boot_completed':'1',
                       'am get-current-user':'0', 'am get-started-user-state 0':'RUNNING_UNLOCKED',
                       'pm path --user 0 '+APP:'package:app', 'pm path --user 0 '+TEST:'package:test',
                       'pm list instrumentation '+APP:f'instrumentation:{TEST}/{RUNNER} (target={APP})'}
        self.logs = events(f"""
1730000000.001 4900 4900 I C38Boot: STOP
1730000000.010 1000 1000 I am_proc_start: [0,4500,10400,{APP},service,x]
1730000000.050 4901 4901 I C38Boot: START
1730000000.100 1000 1000 I am_proc_start: [0,4501,10400,{APP},instrumentation,x]
1730000000.120 4501 4501 I C38Boot: ATTACH
1730000000.125 4501 4501 I C38Boot: private details
1730000000.130 4501 4501 I C38Boot: APP
1730000000.140 1000 1000 I am_proc_start: [0,4502,10401,{APP}:other,service,x]
1730000001.000 4902 4902 I C38Boot: END
""")
    def read(self, key):
        return self.inputs.get(key,'')

    def test_readiness_requires_all_indicators(self):
        self.assertEqual(('ready',(NEW,'0')), ready_sample(self.read,OLD,TEST))
        for key in self.inputs:
            self.assertIsNone(ready_sample(lambda x:'' if x==key else self.read(x),OLD,TEST)[1])
        self.assertIsNone(ready_sample(self.read,NEW,TEST)[1])

    def test_unknown_tool_fallback_does_not_override_locked(self):
        self.inputs['cmd user is-user-unlocked 0']='true'
        self.inputs['am get-started-user-state 0']='RUNNING_LOCKED'
        self.assertEqual('locked_or_unknown',ready_sample(self.read,OLD,TEST)[0])
        self.inputs['am get-started-user-state 0']='Unknown command'
        self.assertEqual('ready',ready_sample(self.read,OLD,TEST)[0])

    def exit(self,code,pid=4501,stamp='500',name=APP):
        return (f'ApplicationExitInfo #0:\n timestamp=2024-10-27 03:33:20.{stamp} pid={pid} realUid=10400 user=0\n'
                f' process={name} reason={code} (name) subreason=0 (unknown) status=0\n')

    def test_idle_must_be_confirmed(self):
        def completed(cmd, timeout):
            self.assertEqual(('cmd activity wait-for-broadcast-idle', 60), (cmd,timeout))
            return 'Waiting...\nAll broadcast queues are idle!'
        self.assertTrue(wait_broadcasts(completed))
        for message in ('', 'Unknown command', 'All broadcast queues are idle!\nError'):
            self.assertFalse(wait_broadcasts(lambda *_: message))

    def test_native_signal_only_for_unique_exit(self):
        details = {}
        native = self.exit(5).replace('status=0','status=11 description=private')
        self.assertEqual('UNRESOLVED',classify(self.logs,native+self.exit(6),'+0000',True,details))
        self.assertEqual({}, details)
        self.assertEqual('CRASH_NATIVE',classify(self.logs,native,'+0000',True,details))
        self.assertEqual(dict(status=11,subreason=0), details)

    def test_anr_is_distinct_from_native_exit(self):
        raw = f"""
1730000000.040 1000 1000 I am_anr: [0,4501,{APP},0,Broadcast of private]
1730000000.201 1000 1000 I am_anr: [0,4500,{APP},0,Input dispatching timed out]
1730000000.202 1000 1000 I am_anr: [0,4501,{APP}:other,0,executing service private]
1730000000.203 1000 1000 I am_anr: [0,4501,{APP},0,Process private failed to complete startup]
1730000000.204 1000 1000 I am_crash: [1000,0,{APP},0,Native crash,private]
"""
        crash = f"""
1730000000.300 4903 4903 F DEBUG   : pid: 4501, tid: 4502, name: private  >>> {APP} <<<
1730000000.301 4904 4904 F DEBUG   : signal 11 (SIGSEGV), code 1 (SEGV_MAPERR)
1730000000.302 4903 4903 F DEBUG   : signal 6 (SIGABRT), code -1 (SI_QUEUE), fault addr --------
1730000000.303 4903 4903 F DEBUG   :     #00 pc 0000abbc /apex/private/libc.so (abort+10)
1730000000.304 4903 4903 F DEBUG   :     #01 pc 1234 /private/libprivate.so (private)
1730000000.305 4903 4903 F DEBUG   : pid: 5500, tid: 5500, name: private  >>> {APP} <<<
1730000000.306 4903 4903 F DEBUG   : signal 11 (SIGSEGV), code 1 (SEGV_MAPERR)
"""
        history = self.logs + events(raw)
        self.assertEqual(dict(anr=[dict(ms=153, category='STARTUP')],
                              native=dict(ms=250, signal=6, code=-1, modules=['libc.so','OTHER'])),
                         incidents(history, raw, crash, True))
        for invalid in [crash+crash, crash.replace('4501','4500'), crash.replace(APP,APP+':other'),
                        crash.replace('1730000000.', '1730000001.'), crash.replace('signal 6','missing')]:
            self.assertNotIn('native', incidents(history, raw, invalid, True))
        self.assertEqual({}, incidents(history, raw, crash, False))
        self.assertEqual({}, incidents(history+[(1730000000600,4900,'ATTACH')], raw, crash, True))

    def test_anr_categories_never_export_details(self):
        for reason, category in [('Broadcast of Intent, private', 'BROADCAST'),
                                 ('Input dispatching timed out private', 'INPUT'),
                                 ('executing service private', 'SERVICE'),
                                 ('ContentProvider not responding private', 'PROVIDER'),
                                 ('unknown private', 'OTHER')]:
            raw = f'1730000000.200 1000 1000 I am_anr: [0,4501,{APP},0,{reason}]'
            self.assertEqual(dict(anr=[dict(ms=150, category=category)]),
                             incidents(self.logs, raw, '', True))
        self.assertEqual([], events(f'1730000000.200 1000 1000 I am_proc_start: [0,999,42,other,service,{APP}]'))

    def test_cpu_extension_needs_the_exact_process(self):
        raw = ('1730000000.500 1000 1000 I ActivityManager: Extending process start timeout '
               'by 7000ms for ProcessRecord{aa00 4501:'+APP+'/u0a110}')
        self.assertEqual(dict(startup_extensions=[dict(ms=450, extra_ms=7000)]),
                         incidents(self.logs, raw, '', True))
        for invalid in [raw.replace('4501','4500'), raw.replace(APP,APP+':other'),
                        raw.replace('1730000000.', '1730000001.')]:
            self.assertEqual({}, incidents(self.logs, invalid, '', True))

    def test_failed_collection_keeps_both_incidents_without_raw_log(self):
        lines = f"""
1730000000.050 4901 4901 I C38Boot: START
1730000000.120 4501 4501 I C38Boot: ATTACH
1730000000.203 1000 1000 I am_anr: [0,4501,{APP},0,Process private failed to complete startup]
1730000001.000 4902 4902 I C38Boot: END
"""
        def read(cmd, timeout=6):
            if cmd.startswith('logcat -b main'):
                return lines
            if cmd.startswith('logcat -b crash'):
                return f"""
1730000000.300 4903 4903 F DEBUG: pid: 4501, tid: 4501, name: private  >>> {APP} <<<
1730000000.302 4903 4903 F DEBUG: signal 6 (SIGABRT), code -1 (SI_QUEUE), private
"""
            return {'cat /proc/sys/kernel/random/boot_id': NEW,
                    'dumpsys activity exit-info '+APP: self.exit(5),
                    'date +%z': '+0000', 'getprop ro.hw_timeout_multiplier': '1'}[cmd]
        with tempfile.TemporaryDirectory() as folder, patch.object(restart, 'shell', read):
            out = Path(folder)
            (out/'instrument.txt').write_text('INSTRUMENTATION_CODE: 0')
            with self.assertRaises(SystemExit):
                restart.collect(out, NEW, 0)
            raw = (out/'restart.json').read_text()
            self.assertNotIn('private', raw)
            result = json.loads(raw)
            self.assertEqual('CRASH_NATIVE', result['exit_reason'])
            self.assertEqual(1, result['hw_timeout_multiplier'])
            self.assertEqual('STARTUP', result['incidents']['anr'][0]['category'])
            self.assertEqual(6, result['incidents']['native']['signal'])

    def test_idle_before_timer_requires_confirmation_and_filters_output(self):
        with tempfile.TemporaryDirectory() as folder:
            out = Path(folder)
            for text, ok in [("private", False), ("private\nAll broadcast queues are idle!", True)]:
                with patch.object(restart, 'shell', return_value=text):
                    if ok:
                        restart.confirm_idle(out)
                    else:
                        with self.assertRaises(SystemExit):
                            restart.confirm_idle(out)
                saved = json.loads((out/'broadcasts.json').read_text())
                self.assertEqual({'idle', 'elapsed_ms'}, set(saved))
                self.assertEqual(ok, saved['idle'])

    def test_exit_types(self):
        self.assertEqual(7,len(self.logs))
        for code,name in [(3,'LOW_MEMORY'),(4,'CRASH'),(5,'CRASH_NATIVE'),(6,'ANR')]:
            self.assertEqual(name,classify(self.logs,self.exit(10)+self.exit(code),'+0000',True))

    def test_ambiguous_missing_or_forced_exit(self):
        for dump in [self.exit(10), self.exit(11), self.exit(0), self.exit(6,4500), self.exit(4,stamp='001'),
                     self.exit(5,name=APP+':other'),self.exit(3)+self.exit(6),'']:
            self.assertEqual('UNRESOLVED',classify(self.logs,dump,'+0000',True))
        self.assertEqual('UNRESOLVED',classify(self.logs,self.exit(3),'+0000',False))
        self.assertEqual('UNRESOLVED',classify(self.logs[:-1],self.exit(3),'+0000',True))


if __name__=='__main__':
    unittest.main()
