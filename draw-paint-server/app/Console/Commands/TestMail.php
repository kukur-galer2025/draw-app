<?php

namespace App\Console\Commands;

use Illuminate\Console\Command;
use Illuminate\Support\Facades\Mail;

/** Sends one mail right away and says what went wrong, because reset mails fail silently in the background. */
class TestMail extends Command
{
    protected $signature = 'collab:tes-email {alamat}';

    protected $description = 'Send a test mail with the current MAIL_* settings';

    public function handle(): int
    {
        if (config('mail.default') === 'log') {
            $this->error('MAIL_MAILER masih "log": email hanya ditulis ke log, tidak dikirim.');

            return self::FAILURE;
        }
        try {
            Mail::raw('Email dari Prima-Notes sudah berfungsi. Tautan lupa kata sandi akan terkirim lewat alamat ini.',
                fn ($m) => $m->to($this->argument('alamat'))->subject('Tes email Prima-Notes'));
        } catch (\Throwable $e) {
            $this->error('Gagal mengirim: '.$e->getMessage());

            return self::FAILURE;
        }
        $this->info('Email tes terkirim ke '.$this->argument('alamat').'.');

        return self::SUCCESS;
    }
}
