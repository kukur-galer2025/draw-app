<!DOCTYPE html>
<html lang="id">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>{{ $subject }}</title>
</head>
<body style="margin:0;padding:0;background:#f3f1ea;font-family:Arial,Helvetica,sans-serif;color:#1f2723">
  <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="background:#f3f1ea">
    <tr><td align="center" style="padding:32px 16px">
      <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="max-width:520px;background:#ffffff;border:1px solid #dedacd;border-radius:12px">
        <tr><td style="padding:32px 32px 8px;font-family:Georgia,'Times New Roman',serif;font-size:22px;color:#17392c">Draw Paint</td></tr>
        <tr><td style="padding:8px 32px;font-size:16px;line-height:1.6">
          <p style="margin:0 0 16px">Halo, {{ $name }}.</p>
          <p style="margin:0 0 24px">Ada permintaan untuk mengatur ulang kata sandi akun Draw Paint Anda.</p>
          <p style="margin:0 0 24px"><a href="{{ $actionUrl }}" style="display:inline-block;background:#1f4a39;color:#ffffff;text-decoration:none;padding:14px 24px;border-radius:10px;font-weight:bold">{{ $actionText }}</a></p>
          <p style="margin:0 0 16px">Tautan ini berlaku {{ $minutes }} menit. Kalau bukan Anda yang meminta, abaikan email ini. Kata sandi Anda tidak berubah.</p>
        </td></tr>
        <tr><td style="padding:8px 32px 32px;font-size:13px;line-height:1.6;color:#5c655f">
          Tombolnya tidak bisa dibuka? Salin alamat ini ke browser:<br>
          <a href="{{ $actionUrl }}" style="color:#1f4a39;word-break:break-all">{{ $actionUrl }}</a>
        </td></tr>
      </table>
    </td></tr>
  </table>
</body>
</html>
