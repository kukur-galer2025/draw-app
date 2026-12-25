<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /** PowerPoint and Word files being turned into a PDF for one user. Rows and files live for hours, not days. */
    public function up(): void
    {
        Schema::create('conversions', function (Blueprint $t) {
            $t->ulid('id')->primary();
            $t->foreignId('user_id')->constrained()->cascadeOnDelete();
            $t->string('extension', 8);
            $t->unsignedBigInteger('size');
            $t->string('status', 16)->default('uploading');
            $t->string('error', 300)->nullable();
            $t->timestamps();
            $t->index(['user_id', 'status']);
            $t->index('created_at');
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('conversions');
    }
};
