<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * One row per person per comment they should know about: they were mentioned, someone replied in
     * their thread, or a new question was asked in one of their notebooks. Ids are time ordered, so
     * a device only has to remember the newest id it already showed.
     */
    public function up(): void
    {
        Schema::create('alerts', function (Blueprint $table) {
            $table->ulid('id')->primary();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->foreignUlid('notebook_id')->constrained()->cascadeOnDelete();
            $table->foreignUlid('comment_id')->constrained()->cascadeOnDelete();
            $table->string('kind', 16);
            $table->timestamp('read_at')->nullable();
            $table->timestamps();
            $table->unique(['user_id', 'comment_id']);
            $table->index(['user_id', 'read_at']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('alerts');
    }
};
