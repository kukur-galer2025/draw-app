<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\Schema;
use Illuminate\Support\Str;

return new class extends Migration
{
    /** Accounts made with Google have no password until their owner asks for one by e-mail. */
    public function up(): void
    {
        Schema::table('users', fn (Blueprint $t) => $t->string('password')->nullable()->change());
    }

    public function down(): void
    {
        DB::table('users')->whereNull('password')->update(['password' => Hash::make(Str::random(48))]);
        Schema::table('users', fn (Blueprint $t) => $t->string('password')->nullable(false)->change());
    }
};
