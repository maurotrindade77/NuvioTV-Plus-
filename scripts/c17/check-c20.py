"""Verify Android method selection and reject missing XML, errors and skipped methods."""
from pathlib import Path
from xml.etree import ElementTree as ET
import re, sys
out = Path(sys.argv[1])
tests = [c for p in out.glob('TEST-*.xml') for c in ET.parse(p).iter('testcase')]
assert tests and not any(len(c) for c in tests), out
actual = {(c.get('classname'), c.get('name')) for c in tests}
for selected in sys.argv[2].split(','):
    name, sep, method = selected.partition('#')
    methods = {key for cls, key in actual if cls == name}
    assert methods and (not sep or method in methods), selected
    simple = name.rsplit('.',1)[1]
    if not sep and simple in {'C44VodSeekAndroidTest', 'C32RemoteTest', 'SourceNavigationDuringSearchTest', 'DnsDiagnosticLayoutTest', 'C32PlaybackRouteTest','C19PlaybackUsageAndroidTest','C20PlaybackUsageAndroidTest',
                              'C19UsagePanelTest','C20UsagePanelTest','C20SecureMediaTest',
                              'StreamFilterRemoteTest','EpisodeSourcesRemoteTest','StreamSourcesPanelRemoteTest',
                              'ProductionPlaybackRecoveryTest','C21RangeTest','C22LocalToolsTest','C23SourceCardTest','C28LogReaderTest','C28PlaybackLogTest'}:
        source, = Path('app/src/androidTest').rglob(simple+'.kt')
        expected = set(re.findall(r'@Test(?:\([^)]*\))?\s+fun (\w+)\(',source.read_text().split('class WindowBoundaryTest')[0]))
        if simple == 'C44VodSeekAndroidTest':
            assert {'directRangeAndResume', 'transient502AndResume', 'persistent502PauseRebuildAndResume'} <= expected, expected
        assert expected and expected == methods, (simple, expected ^ methods)
assert len(actual) == len(tests)
