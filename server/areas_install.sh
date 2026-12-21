#!/bin/bash
# Φάρος pharmacy-area list – install on the Oracle server (Ubuntu / Debian).
#   curl -fsSL https://raw.githubusercontent.com/polemarxos/Android-Faros/main/server/areas_install.sh | sudo bash
# Once a month it rebuilds data/pharmacy_areas.json with tools/pharmacy_areas.py (vrisko.gr refuses GitHub's
# servers) and pushes it to the repo; the app downloads the list from there. Run it again to update or test.
# Needs a GitHub token in /etc/faros-github.token (fine-grained, only Android-Faros, Contents: Read and write).
set -e
[ "$(id -u)" = 0 ] || { echo "Run with sudo"; exit 1; }
TOKEN_FILE=/etc/faros-github.token
if [ ! -s "$TOKEN_FILE" ]; then
  echo "✗ No GitHub token in $TOKEN_FILE."
  echo "  1. github.com → Settings → Developer settings → Fine-grained tokens → Generate new token"
  echo "     Repository access: Only select repositories → Android-Faros; Permissions: Contents → Read and write"
  echo "  2. sudo nano $TOKEN_FILE   (paste the token, save)   then   sudo chmod 600 $TOKEN_FILE"
  echo "  3. Run this installer again."
  exit 1
fi
chmod 600 "$TOKEN_FILE"
command -v python3 >/dev/null || apt-get install -y python3
command -v git >/dev/null || apt-get install -y git
DIR=/opt/faros-areas
mkdir -p $DIR /var/lib/faros-areas
cat > $DIR/run.sh <<'EOF'
#!/bin/bash
# Rebuilds the pharmacy-area list and pushes it if it changed. The token is sent as a header, never stored in git.
set -e
REPO=/var/lib/faros-areas/repo
AUTH="Authorization: Basic $(printf 'x-access-token:%s' "$(tr -d ' \r\n' < /etc/faros-github.token)" | base64 -w0)"
git_() { git -c http.extraHeader="$AUTH" "$@"; }
if [ -d $REPO/.git ]; then
  git_ -C $REPO fetch -q --depth 1 origin main && git -C $REPO reset -q --hard origin/main
else
  git_ clone -q --depth 1 https://github.com/polemarxos/Android-Faros.git $REPO
fi
cd $REPO
python3 tools/pharmacy_areas.py
git add data/pharmacy_areas.json app/src/main/assets/pharmacy_areas.json tools/pharmacy_areas_cache.json tools/pharmacy_coords_cache.json
if git diff --cached --quiet; then
  echo "Pharmacy areas: no change"
else
  git -c user.name=polemarxos -c user.email=polemarxos@users.noreply.github.com commit -q -m "Pharmacy areas: update from vrisko.gr"
  git_ push -q origin HEAD:main
  echo "Pharmacy areas: new list pushed"
fi
EOF
chmod 755 $DIR/run.sh
cat > /etc/systemd/system/faros-areas.service <<EOF
[Unit]
Description=Φάρος pharmacy-area list (vrisko.gr → GitHub)
After=network-online.target
Wants=network-online.target

[Service]
Type=oneshot
ExecStart=$DIR/run.sh
EOF
cat > /etc/systemd/system/faros-areas.timer <<EOF
[Unit]
Description=Φάρος pharmacy-area list, once a month

[Timer]
OnCalendar=monthly
RandomizedDelaySec=6h
Persistent=true

[Install]
WantedBy=timers.target
EOF
systemctl daemon-reload
systemctl enable --now faros-areas.timer >/dev/null 2>&1
echo "Running it once now (a few minutes)…"
if systemctl start faros-areas.service; then
  echo "✓ Done:"; journalctl -u faros-areas -n 6 --no-pager -o cat
  echo "  Next run: $(systemctl list-timers faros-areas.timer --no-pager | sed -n 2p | awk '{print $1, $2, $3}')"
else
  echo "✗ It failed:"; journalctl -u faros-areas -n 15 --no-pager -o cat
  echo "  (\"403\" = vrisko.gr refuses this server too; a git error = check the token)"
fi
