#!/bin/bash
# Geçici deneme: bildirim kumandası emülatörde
O=$PWD/deneme/out; mkdir -p $O /tmp/d; exec > $O/log.txt 2>&1 < /dev/null; set -x
P=com.virtus.macroblue; SDK=$ANDROID_HOME; export PATH=$SDK/platform-tools:$SDK/emulator:$SDK/cmdline-tools/latest/bin:$PATH
python3 -c "import cryptography" || pip install cryptography
python3 - <<'PY'
import base64,datetime,json
from cryptography import x509
from cryptography.x509.oid import NameOID
from cryptography.hazmat.primitives import hashes,serialization as s
from cryptography.hazmat.primitives.asymmetric import rsa
k=rsa.generate_private_key(65537,2048); n=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,'MaCRoBLue')])
c=x509.CertificateBuilder().subject_name(n).issuer_name(n).public_key(k.public_key()).serial_number(7).not_valid_before(datetime.datetime(2020,1,1)).not_valid_after(datetime.datetime(2040,1,1)).sign(k,hashes.SHA256())
open('/tmp/d/client.pem','wb').write(c.public_bytes(s.Encoding.PEM)); b=lambda x: base64.b64encode(x).decode()
open('/tmp/d/tv_identity','w').write(b(k.private_bytes(s.Encoding.DER,s.PrivateFormat.PKCS8,s.NoEncryption()))+'\n'+b(c.public_bytes(s.Encoding.DER)))
json.dump({"settings":{"lastHost":"tv:Salon TV","autoUpdateCheck":False,"devices":[{"address":"tv:Salon TV","name":"Salon TV","kind":"TV","lastUsed":2,"host":"10.0.2.2"},{"address":"tv:Yatak TV","name":"Yatak TV","kind":"TV","host":"10.0.2.2"},{"address":"02:00:00:00:00:11","name":"Bilgisayar","kind":"COMPUTER","lastUsed":1}]}},open('/tmp/d/state.json','w'))
PY
start_tv(){ python3 -u deneme/faketv.py /tmp/d >> $O/tv.txt 2>&1 & TV=$!; }
start_tv
export ANDROID_AVD_HOME=$HOME/.android/avd; mkdir -p $ANDROID_AVD_HOME
yes | sdkmanager "platform-tools" "emulator" "system-images;android-34;google_apis;x86_64" > /dev/null 2>&1
echo no | avdmanager create avd -n t -k "system-images;android-34;google_apis;x86_64" -d pixel_6 2>&1 | tail -5; emulator -list-avds
emulator -avd t -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot -memory 3072 > /tmp/emu.txt 2>&1 &
timeout 90 adb wait-for-device || { tail -20 /tmp/emu.txt; emulator -accel-check; kill $TV; adb kill-server; exit; }; for i in $(seq 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 3; done; sleep 15
adb root; sleep 3; adb wait-for-device
adb install -r app/build/outputs/apk/release/app-release.apk
for p in BLUETOOTH_CONNECT BLUETOOTH_SCAN BLUETOOTH_ADVERTISE POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$p; done
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell mkdir -p /data/data/$P/files
adb push /tmp/d/state.json /data/data/$P/files/; adb push /tmp/d/tv_identity /data/data/$P/files/
adb shell "chown -R $U:$U /data/data/$P/files; restorecon -R /data/data/$P"
shot(){ adb exec-out screencap -p > $O/$1.png; }
tapd(){ timeout 20 adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1; adb shell cat /sdcard/u.xml > $O/ui.xml; python3 - "$1" > /tmp/xy <<'PY'
import re,sys
for n in re.findall(r'<node [^>]*>',open('deneme/out/ui.xml',encoding='utf8').read()):
    if f'content-desc="{sys.argv[1]}"' in n or f'text="{sys.argv[1]}"' in n:
        a=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n)[1]))); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
PY
echo "DOKUN $1 @ $(cat /tmp/xy)"; [ -s /tmp/xy ] && adb shell input tap $(cat /tmp/xy); sleep 2; }
adb shell settings put secure lock_screen_show_silent_notifications 1; adb shell settings put secure lock_screen_show_notifications 1
adb shell am start -W -n $P/.MainActivity; sleep 10
adb shell input keyevent HOME; sleep 2; adb shell cmd statusbar expand-notifications; sleep 3; shot 1_shade
tapd "Ses aç"; tapd "Oynat / duraklat"; tapd "Yatak TV"; sleep 2; shot 2_tv2; tapd "Kanal yukarı"
tapd "Bilgisayar"; shot 3_pc; sleep 10; shot 4_pc_fail; cp $O/ui.xml $O/ui_pc.xml
adb shell cmd statusbar collapse; sleep 2; adb shell cmd statusbar expand-notifications; sleep 2; shot 5_pc_reopen
tapd "Salon TV"; sleep 2; shot 6_tv1; tapd "Collapse"; shot 7_collapsed; tapd "Sessiz"
adb shell locksettings set-pin 1234 >/dev/null; adb shell input keyevent SLEEP; sleep 2; adb shell input keyevent WAKEUP; sleep 3; shot 8_lock; tapd "Sonraki"; shot 9_lock_tap
echo "--- TV"; cat $O/tv.txt; echo "--- SÜREÇ"; adb shell pidof $P; adb logcat -d | grep -E "FATAL EXCEPTION|Bad notification|RemoteServiceException|E AndroidRuntime" | head -20

kill $TV; adb emu kill; sleep 2; adb kill-server; date
