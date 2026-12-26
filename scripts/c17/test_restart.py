import unittest
from restart import APP, RUNNER, classify, events, ready_sample, wait_broadcasts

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
