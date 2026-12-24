<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::table('users', function (Blueprint $t) {
            $t->string('color', 9)->nullable();
            $t->string('google_id', 64)->nullable()->unique();
            $t->string('avatar_url', 500)->nullable();
        });

        Schema::create('notebooks', function (Blueprint $t) {
            $t->ulid('id')->primary();
            $t->foreignId('owner_id')->constrained('users')->cascadeOnDelete();
            $t->string('title', 120);
            $t->json('paper')->nullable();
            $t->json('settings')->nullable();
            $t->string('client_ref', 64)->nullable();
            // Last sequence number handed out for this notebook's op log.
            $t->unsignedBigInteger('head_seq')->default(0);
            // Optimistic concurrency for metadata edits.
            $t->unsignedInteger('version')->default(1);
            $t->timestamps();
            $t->softDeletes();
            $t->unique(['owner_id', 'client_ref']);
            $t->index(['owner_id', 'deleted_at']);
        });

        Schema::create('notebook_members', function (Blueprint $t) {
            $t->id();
            $t->foreignUlid('notebook_id')->constrained()->cascadeOnDelete();
            $t->foreignId('user_id')->constrained()->cascadeOnDelete();
            $t->string('role', 16);
            $t->foreignId('invited_by')->nullable()->constrained('users')->nullOnDelete();
            $t->unsignedBigInteger('last_seen_seq')->default(0);
            $t->timestamp('last_active_at')->nullable();
            $t->timestamps();
            $t->unique(['notebook_id', 'user_id']);
            $t->index(['user_id', 'notebook_id']);
        });

        Schema::create('pages', function (Blueprint $t) {
            $t->ulid('id')->primary();
            $t->foreignUlid('notebook_id')->constrained()->cascadeOnDelete();
            $t->unsignedInteger('position');
            $t->json('paper')->nullable();
            $t->string('client_ref', 64)->nullable();
            $t->foreignId('created_by')->nullable()->constrained('users')->nullOnDelete();
            $t->ulid('snapshot_asset_id')->nullable();
            $t->unsignedBigInteger('snapshot_seq')->default(0);
            // Ops of this page with seq <= ops_floor were pruned (load the snapshot).
            $t->unsignedBigInteger('ops_floor')->default(0);
            $t->timestamps();
            $t->softDeletes();
            $t->unique(['notebook_id', 'client_ref']);
            $t->index(['notebook_id', 'deleted_at', 'position']);
        });

        Schema::create('ops', function (Blueprint $t) {
            $t->id();
            $t->foreignUlid('notebook_id')->constrained()->cascadeOnDelete();
            $t->unsignedBigInteger('seq');
            $t->ulid('page_id')->nullable();
            $t->foreignId('user_id')->nullable()->constrained()->nullOnDelete();
            $t->string('client_op_id', 64);
            $t->string('type', 40);
            $t->json('payload')->nullable();
            $t->timestamp('created_at')->useCurrent();
            $t->unique(['notebook_id', 'seq']);
            $t->unique(['notebook_id', 'user_id', 'client_op_id']);
            $t->index(['notebook_id', 'page_id', 'seq']);
        });

        Schema::create('assets', function (Blueprint $t) {
            $t->ulid('id')->primary();
            $t->foreignUlid('notebook_id')->constrained()->cascadeOnDelete();
            $t->foreignId('uploaded_by')->nullable()->constrained('users')->nullOnDelete();
            $t->string('kind', 16);
            $t->string('mime', 100);
            $t->unsignedBigInteger('size');
            $t->char('sha256', 64);
            $t->string('disk', 32);
            $t->string('path', 300);
            $t->string('filename', 200)->nullable();
            $t->json('meta')->nullable();
            $t->timestamps();
            $t->unique(['notebook_id', 'sha256']);
        });

        Schema::create('uploads', function (Blueprint $t) {
            $t->ulid('id')->primary();
            $t->foreignUlid('notebook_id')->constrained()->cascadeOnDelete();
            $t->foreignId('user_id')->constrained()->cascadeOnDelete();
            $t->string('kind', 16);
            $t->string('mime', 100);
            $t->string('filename', 200)->nullable();
            $t->unsignedBigInteger('size');
            $t->char('sha256', 64);
            $t->unsignedInteger('chunk_size');
            $t->unsignedInteger('chunk_count');
            $t->json('meta')->nullable();
            $t->ulid('asset_id')->nullable();
            $t->timestamp('completed_at')->nullable();
            $t->timestamps();
            $t->index(['completed_at', 'created_at']);
        });

        Schema::create('snapshots', function (Blueprint $t) {
            $t->id();
            $t->foreignUlid('notebook_id')->constrained()->cascadeOnDelete();
            $t->ulid('page_id');
            $t->foreignUlid('asset_id')->constrained('assets')->cascadeOnDelete();
            $t->unsignedBigInteger('seq');
            $t->foreignId('created_by')->nullable()->constrained('users')->nullOnDelete();
            $t->timestamp('created_at')->useCurrent();
            $t->index(['page_id', 'seq']);
        });

        Schema::create('recordings', function (Blueprint $t) {
            $t->ulid('id')->primary();
            $t->foreignUlid('notebook_id')->constrained()->cascadeOnDelete();
            $t->foreignId('created_by')->nullable()->constrained('users')->nullOnDelete();
            $t->string('title', 120);
            $t->foreignUlid('asset_id')->nullable()->constrained('assets')->nullOnDelete();
            $t->unsignedBigInteger('duration_ms')->default(0);
            $t->timestamp('started_at')->nullable();
            $t->json('marks')->nullable();
            $t->string('client_ref', 64)->nullable();
            $t->timestamps();
            $t->unique(['notebook_id', 'client_ref']);
        });

        Schema::create('invites', function (Blueprint $t) {
            $t->id();
            $t->foreignUlid('notebook_id')->constrained()->cascadeOnDelete();
            // Only a hash is stored; the token itself is shown once.
            $t->char('token_hash', 64)->unique();
            $t->string('token_hint', 8);
            $t->string('role', 16);
            $t->foreignId('created_by')->nullable()->constrained('users')->nullOnDelete();
            $t->timestamp('expires_at')->nullable();
            $t->unsignedInteger('max_uses')->nullable();
            $t->unsignedInteger('uses')->default(0);
            $t->timestamp('revoked_at')->nullable();
            $t->timestamps();
        });

        Schema::create('notebook_events', function (Blueprint $t) {
            $t->id();
            $t->foreignUlid('notebook_id')->constrained()->cascadeOnDelete();
            $t->foreignId('user_id')->nullable()->constrained()->nullOnDelete();
            $t->string('action', 40);
            $t->json('meta')->nullable();
            $t->timestamp('created_at')->useCurrent();
            $t->index(['notebook_id', 'id']);
        });
    }

    public function down(): void
    {
        foreach (['notebook_events', 'invites', 'recordings', 'snapshots', 'uploads', 'assets', 'ops', 'pages', 'notebook_members', 'notebooks'] as $table) {
            Schema::dropIfExists($table);
        }
        Schema::table('users', function (Blueprint $t) {
            $t->dropUnique(['google_id']);
            $t->dropColumn(['color', 'google_id', 'avatar_url']);
        });
    }
};
