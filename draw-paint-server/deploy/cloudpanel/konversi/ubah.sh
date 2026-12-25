#!/bin/bash
# Mengubah satu dokumen Office ke PDF. Dijalankan systemd untuk tiap sambungan ke /run/drawpaint-konversi.sock.
# Masuk: satu baris jenis file (pptx, docx, ...), lalu isi filenya. Keluar: "OK" lalu isi PDF, atau "GAGAL".
set -u
IFS= read -r -n 8 ext || exit 1
case "$ext" in pptx|ppt|docx|doc|odp|odt) ;; *) echo GAGAL; exit 0 ;; esac
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
cat > "$work/dokumen.$ext"
# Hanya dokumen Office sungguhan (ZIP, OLE, RTF). LibreOffice menebak jenis dari isinya, jadi HTML pun akan dibukanya.
case "$(head -c 4 "$work/dokumen.$ext" | od -An -tx1 | tr -d ' \n')" in
  504b0304|d0cf11e0|7b5c7274) ;;
  *) echo GAGAL; exit 0 ;;
esac

# Profil baru tiap kali: makro mati, dan tautan ke file atau alamat lain tidak dibuka.
mkdir -p "$work/profil/user"
cat > "$work/profil/user/registrymodifications.xcu" <<'XCU'
<?xml version="1.0" encoding="UTF-8"?>
<oor:items xmlns:oor="http://openoffice.org/2001/registry" xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
<item oor:path="/org.openoffice.Office.Common/Security/Scripting"><prop oor:name="MacroSecurityLevel" oor:op="fuse"><value>3</value></prop></item>
<item oor:path="/org.openoffice.Office.Common/Security/Scripting"><prop oor:name="DisableMacrosExecution" oor:op="fuse"><value>true</value></prop></item>
<item oor:path="/org.openoffice.Office.Common/Security/Scripting"><prop oor:name="BlockUntrustedRefererLinks" oor:op="fuse"><value>true</value></prop></item>
<item oor:path="/org.openoffice.Office.Writer/Content/Update"><prop oor:name="Link" oor:op="fuse"><value>0</value></prop></item>
</oor:items>
XCU

HOME="$work" "${SOFFICE:-soffice}" "-env:UserInstallation=file://${PROFILE_PREFIX:-}$work/profil" \
  --headless --norestore --nolockcheck --nodefault --convert-to pdf --outdir "$work" "$work/dokumen.$ext" >&2 </dev/null
if [ -s "$work/dokumen.pdf" ]; then
  echo OK
  cat "$work/dokumen.pdf"
else
  echo GAGAL
fi
