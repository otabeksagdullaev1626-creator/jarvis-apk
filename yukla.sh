set -e
pkg install -y git gh openjdk-17 openssl-tool
if gh auth status >/dev/null 2>&1; then gh auth refresh -h github.com -s workflow
else gh auth login -h github.com -p https -w -s workflow; fi
U=$(gh api user -q .login)
cd "$(dirname "$0")"
[ -f ~/jarvis.pass ] || openssl rand -hex 16 > ~/jarvis.pass
P=$(cat ~/jarvis.pass)
[ -f ~/jarvis.jks ] || keytool -genkeypair -keystore ~/jarvis.jks -storepass "$P" -keypass "$P" -alias jarvis -keyalg RSA -keysize 2048 -validity 10000 -dname CN=Jarvis
[ -d .git ] || git init -b main
git config user.name "$U"; git config user.email "$U@users.noreply.github.com"
gh repo view "$U/jarvis-apk" >/dev/null 2>&1 || gh repo create jarvis-apk --public
base64 -w0 ~/jarvis.jks | gh secret set KS_B64 -R "$U/jarvis-apk"
printf %s "$P" | gh secret set KS_PASS -R "$U/jarvis-apk"
gh auth setup-git
git remote get-url origin >/dev/null 2>&1 || git remote add origin "https://github.com/$U/jarvis-apk.git"
git add -A; git commit -m jarvis || true
git push -u origin main
echo "APK 5-10 daqiqada tayyor bo'ladi: https://github.com/$U/jarvis-apk/releases"
