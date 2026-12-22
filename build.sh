#!/bin/bash
set -e
export JAVA_HOME=/scratch/work/jdk
export PATH=$JAVA_HOME/bin:$PATH
A=/scratch/work/android-sdk
BT=$A/build-tools/34.0.0
JAR=$A/platforms/android-34/android.jar
APP=/scratch/work/app
X=/scratch/work/x
B=/scratch/work/build
rm -rf $B && mkdir -p $B/gen $B/classes $B/dex
$BT/aapt2 compile --dir $APP/res -o $B/res.zip
$BT/aapt2 link -o $B/base.apk -I $JAR --manifest $APP/AndroidManifest.xml -R $B/res.zip \
  -A $APP/assets --java $B/gen --min-sdk-version 26 --target-sdk-version 28 \
  --version-code 150 --version-name 150.0 --auto-add-overlay
find $APP/src $B/gen -name '*.java' > $B/sources.txt
javac -J-Xmx512m -nowarn -source 8 -target 8 -bootclasspath $JAR \
  -classpath "$JAR:$X/vosk/classes.jar:$X/jna/classes.jar:$X/onnx/classes.jar" -d $B/classes @$B/sources.txt
find $B/classes -name '*.class' > $B/d8args.txt
echo "$X/vosk/classes.jar" >> $B/d8args.txt
echo "$X/jna/classes.jar" >> $B/d8args.txt
echo "$X/onnx/classes.jar" >> $B/d8args.txt
java -Xmx900m -XX:MaxMetaspaceSize=256m -cp /scratch/work/r8.jar com.android.tools.r8.D8 \
  --release --min-api 24 --lib $JAR --output $B/dex @$B/d8args.txt
cd $B && cp base.apk unaligned.apk
cd $B/dex && for d in classes*.dex; do zip -q -X ../unaligned.apk "$d"; done
cd $B && find $APP/lib -name '*.so' | sed "s|$APP/||" | while read f; do
  ( cd $APP && zip -q -X -0 $B/unaligned.apk "$f" )
done
cd $B && $BT/zipalign -f -p 4 unaligned.apk aligned.apk
if [ ! -f /scratch/work/ks.jks ]; then
keytool -genkeypair -keystore /scratch/work/ks.jks -alias panther -keyalg RSA -keysize 2048 \
  -validity 12000 -storepass panther123 -keypass panther123 \
  -dname "CN=Panther, O=Keshav, C=IN" >/dev/null 2>&1
fi
java -Xmx512m -jar $BT/lib/apksigner.jar sign --ks /scratch/work/ks.jks \
  --ks-pass pass:panther123 --key-pass pass:panther123 --out $B/Panther.apk aligned.apk
java -Xmx512m -jar $BT/lib/apksigner.jar verify $B/Panther.apk
ls -lh $B/Panther.apk
