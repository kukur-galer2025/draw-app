<!DOCTYPE html>
<html lang="id">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>{{ $subject }}</title>
</head>
<body style="margin:0;padding:0;background:#f6f7f9;font-family:Arial,Helvetica,sans-serif;color:#191a1e">
  <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="background:#f6f7f9">
    <tr><td align="center" style="padding:32px 16px">
      <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="max-width:520px;background:#ffffff;border:1px solid #e4e6ec;border-radius:20px">
        <tr><td style="padding:32px 32px 8px;font-size:20px;font-weight:bold;color:#4543b5">Prima-Notes</td></tr>
        <tr><td style="padding:8px 32px;font-size:16px;line-height:1.6">
          <p style="margin:0 0 16px">Halo, {{ $name }}.</p>
          <p style="margin:0 0 24px">Ada permintaan untuk mengatur ulang kata sandi akun Prima-Notes-mu.</p>
          <p style="margin:0 0 24px"><a href="{{ $actionUrl }}" style="display:inline-block;background:#5856d6;color:#ffffff;text-decoration:none;padding:14px 24px;border-radius:13px;font-weight:bold">{{ $actionText }}</a></p>
          <p style="margin:0 0 16px">Tautan ini berlaku {{ $minutes }} menit. Kalau bukan kamu yang meminta, abaikan email ini. Kata sandimu tidak berubah.</p>
        </td></tr>
        <tr><td style="padding:8px 32px 32px;font-size:13px;line-height:1.6;color:#636874">
          Tombolnya tidak bisa dibuka? Salin alamat ini ke browser:<br>
          <a href="{{ $actionUrl }}" style="color:#4543b5;word-break:break-all">{{ $actionUrl }}</a>
        </td></tr>
      </table>
    </td></tr>
  </table>
</body>
</html>
