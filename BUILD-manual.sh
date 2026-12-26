set -e
export JAVA_HOME=$HOME/workspace/android-build/tools/jdk-17.0.21.1+2
export PATH=$JAVA_HOME/bin:$PATH
BT=$HOME/workspace/android-build/tools/sdk/build-tools/34.0.0
AJ=$HOME/workspace/android-build/tools/sdk/platforms/android-34/android.jar
APP=$HOME/workspace/android-build/app
DEPS=$HOME/workspace/android-build/deps
OUT=$HOME/workspace/android-build/out
rm -rf $OUT && mkdir -p $OUT/res $OUT/classes $OUT/dex $OUT/libs $OUT/gen $OUT/merged-res
# extract classes.jar from AARs
for aar in $DEPS/*.aar; do
  n=$(basename $aar .aar)
  mkdir -p $OUT/libs/$n && cd $OUT/libs/$n && unzip -oq $aar
done
# merge resources: app + library res, combining values xml entries
python3 - <<'PYEOF'
import os, shutil, glob
import xml.etree.ElementTree as ET
home=os.path.expanduser('~')
out=f'{home}/workspace/android-build/out'
merged=f'{out}/merged-res'
shutil.rmtree(merged, ignore_errors=True); os.makedirs(merged)
sources=[f'{home}/workspace/android-build/app/res']+sorted(glob.glob(f'{out}/libs/*/res'))
for src in sources:
    for root,dirs,files in os.walk(src):
        rel=os.path.relpath(root,src)
        for f in files:
            dst_dir=os.path.join(merged,rel) if rel!='.' else merged
            os.makedirs(dst_dir,exist_ok=True)
            dst=os.path.join(dst_dir,f)
            if f.endswith('.xml') and os.path.basename(dst_dir).startswith('values'):
                # combine entries into one values file per dir
                target=os.path.join(dst_dir,'values.xml')
                try: new_root=ET.parse(os.path.join(root,f)).getroot()
                except Exception: continue
                if os.path.exists(target):
                    tree=ET.parse(target); troot=tree.getroot()
                    existing={(c.tag,c.get('name')) for c in troot}
                    for c in new_root:
                        if (c.tag,c.get('name')) not in existing: troot.append(c)
                    tree.write(target,encoding='utf-8',xml_declaration=True)
                else:
                    shutil.copy(os.path.join(root,f),target)
            elif not os.path.exists(dst):
                shutil.copy(os.path.join(root,f),dst)
print('res merged')
PYEOF
$BT/aapt2 compile --dir $OUT/merged-res -o $OUT/res.zip
$BT/aapt2 link -o $OUT/base.apk -I $AJ --manifest $APP/AndroidManifest.xml -A $APP/assets $OUT/res.zip --java $OUT/gen \
  --extra-packages androidx.media3.exoplayer:androidx.core:androidx.lifecycle.runtime
CP=$AJ
for j in $OUT/libs/*/classes.jar $DEPS/*.jar; do CP=$CP:$j; done
javac -encoding UTF-8 -source 8 -target 8 -classpath $CP -d $OUT/classes $(find $APP/src $OUT/gen -name '*.java')
# dex: app classes + all library jars (d8 desugars)
$BT/d8 --lib $AJ --min-api 26 --output $OUT/dex $(find $OUT/classes -name '*.class') $OUT/libs/*/classes.jar $DEPS/*.jar
cd $OUT && cp base.apk unsigned.apk && zip -q -j unsigned.apk dex/*.dex
$BT/zipalign -p -f 4 unsigned.apk aligned.apk
mkdir -p $HOME/workspace/downloads
$BT/apksigner sign --ks $HOME/workspace/android-build/debug.keystore --ks-pass pass:android --key-pass pass:android --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --out $HOME/workspace/downloads/livetv20.apk aligned.apk
$BT/apksigner verify --verbose --print-certs $HOME/workspace/downloads/livetv20.apk | head -3
$BT/aapt dump badging $HOME/workspace/downloads/livetv20.apk | head -8
ls -lh $HOME/workspace/downloads/livetv20.apk
