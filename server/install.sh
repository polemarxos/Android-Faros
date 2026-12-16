#!/bin/bash
# Φάρος push helper – install or update on the Oracle server (Ubuntu / Debian), next to the Warhammer Survivors helper.
#   curl -fsSL https://raw.githubusercontent.com/polemarxos/Android-Faros/main/server/install.sh | sudo bash
# Uses the Firebase key the Warhammer Survivors helper already has (/etc/wsagent-fcm.json, project notifications-whs).
set -e
[ "$(id -u)" = 0 ] || { echo "Run with sudo"; exit 1; }
SRC=https://raw.githubusercontent.com/polemarxos/Android-Faros/main/server
DIR=/opt/faros-push
KEY=/etc/wsagent-fcm.json
[ -f /etc/faros-fcm.json ] && KEY=/etc/faros-fcm.json
if [ ! -f "$KEY" ]; then
  echo "✗ No Firebase key: neither /etc/wsagent-fcm.json nor /etc/faros-fcm.json exists."
  echo "  Copy the Firebase service-account JSON of the notifications-whs project to /etc/faros-fcm.json (chmod 600) and run again."
  exit 1
fi
command -v python3 >/dev/null || apt-get install -y python3
command -v openssl >/dev/null || apt-get install -y openssl
mkdir -p $DIR /var/lib/faros-push
for f in faros_push.py regions.json greece.json; do curl -fsSL "$SRC/$f" -o "$DIR/$f.new" && mv "$DIR/$f.new" "$DIR/$f"; done
chmod 755 $DIR/faros_push.py
cat > /etc/systemd/system/faros-push.service <<EOF
[Unit]
Description=Φάρος push helper (earthquakes, fires, weather warnings → Firebase)
After=network-online.target
Wants=network-online.target

[Service]
Environment=FAROS_FCM=$KEY
ExecStart=/usr/bin/python3 $DIR/faros_push.py
Restart=always
RestartSec=15

[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload
systemctl enable faros-push >/dev/null 2>&1
systemctl restart faros-push
sleep 4
if [ "$(systemctl is-active faros-push)" = active ]; then
  echo "✓ Φάρος push helper running (key $KEY)"
  FAROS_FCM=$KEY python3 $DIR/faros_push.py --test && echo "✓ Test message sent – the phone shows it if Φάρος is installed"
  echo "  Log:  journalctl -u faros-push -f"
else
  echo "✗ The helper did not start:"; journalctl -u faros-push -n 20 --no-pager
fi
