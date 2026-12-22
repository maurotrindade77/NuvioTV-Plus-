from pathlib import Path
import subprocess,sys
out=Path(__file__).resolve().parent/'lab'
for label,sha in {'before':'220988c63d74c52dc09db7cb77e47bb34cd7826c','after':'891d1e2761ebcc59179141753effbe0497204af0','c28':'d974cacde72e384437e1ef0e931bf76bc150441a'}.items():
    for n in ['PlayerPlaybackNetworking','PlaybackFallbackCalls','LoggingDataSource','PlaybackConnectionEvents','HlsParameterSetInitDataSource','MediaOriginPolicy']:
        if n=='MediaOriginPolicy' and label=='before':continue
        player='com.nuvio.tv.ui.screens.player'
        network='com.nuvio.tv.core.network'
        pkg= network if n=='MediaOriginPolicy' else player
        file='app/src/main/java/'+pkg.replace('.','/')+'/'+n+'.kt'
        src=subprocess.check_output(['git','-C',sys.argv[1],'show',sha+':'+file],text=True)
        src=src.replace('package '+pkg,'package study.'+label+'\nimport '+pkg+'.*')
        for method in ['bindMediaOrigin','validatedMediaRedirects']:
            src=src.replace('import '+network+'.'+method+'\n','')
        (out/(label+n+'.kt')).write_text(src)
