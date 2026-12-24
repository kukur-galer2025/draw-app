<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * A user's own paper templates (one page image each). Soft-deleted rows stay as tombstones so
     * the user's other devices learn about the deletion instead of uploading the template again.
     */
    public function up(): void
    {
        Schema::create('paper_templates', function (Blueprint $t) {
            $t->id();
            $t->foreignId('user_id')->constrained()->cascadeOnDelete();
            $t->string('client_id', 64);
            $t->string('name', 60);
            $t->json('paper');
            $t->string('disk', 32);
            $t->string('path');
            $t->string('mime', 64);
            $t->unsignedBigInteger('made_at');
            $t->timestamps();
            $t->softDeletes();
            $t->unique(['user_id', 'client_id']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('paper_templates');
    }
};
