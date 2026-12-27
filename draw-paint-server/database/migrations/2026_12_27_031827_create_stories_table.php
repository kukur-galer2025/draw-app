<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /** Handwritten pages that play back in a browser, with the voice recorded while writing. Anyone with the link can open one. */
    public function up(): void
    {
        Schema::create('stories', function (Blueprint $t) {
            $t->ulid('id')->primary();
            $t->foreignId('user_id')->constrained()->cascadeOnDelete();
            $t->string('title', 120);
            $t->string('token_hash', 64)->unique();
            // Encrypted, so the owner can copy the link again.
            $t->text('token');
            // File name => size in bytes, as announced by the app.
            $t->json('files');
            $t->unsignedSmallInteger('pages');
            $t->unsignedInteger('length_ms');
            $t->boolean('voice');
            $t->timestamp('published_at')->nullable();
            $t->timestamp('expires_at');
            $t->timestamps();
            $t->index(['user_id', 'expires_at']);
            $t->index('expires_at');
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('stories');
    }
};
