<?php
// Shared image upload handling for both api/ and admin/.
// Files land in admin/uploads/<subdir>/ — that tree is served static only
// (admin/uploads/.htaccess denies PHP/CGI execution). Stored paths are
// relative to admin/, e.g. "uploads/customers/jane-a1b2c3d4.jpg", matching
// items.image_url so the Android client's URL resolution works unchanged.
declare(strict_types=1);

const UPLOAD_MAX_BYTES = 5 * 1024 * 1024;
const UPLOAD_ALLOWED_MIME = [
    'image/jpeg' => 'jpg',
    'image/png'  => 'png',
    'image/webp' => 'webp',
    'image/gif'  => 'gif',
];

/** Absolute path of the uploads tree (admin/uploads), regardless of caller. */
function uploads_base_dir(): string {
    return dirname(__DIR__) . '/admin/uploads';
}

/** True when $_FILES[key] actually carries an upload (vs. an untouched field). */
function upload_present(?array $file): bool {
    return $file && ($file['error'] ?? UPLOAD_ERR_NO_FILE) !== UPLOAD_ERR_NO_FILE;
}

/**
 * Validate and store one uploaded image.
 *
 * @param array  $file   A single $_FILES entry.
 * @param string $subdir Bucket under uploads/ — "items", "customers".
 * @param string $slug   Human-readable filename stem; sanitized here.
 * @return string Relative URL: "uploads/<subdir>/<name>.<ext>"
 * @throws RuntimeException on any validation or filesystem failure.
 */
function save_uploaded_image(array $file, string $subdir, string $slug): string {
    if (($file['error'] ?? UPLOAD_ERR_NO_FILE) !== UPLOAD_ERR_OK) {
        throw new RuntimeException('Upload failed (code ' . ($file['error'] ?? '?') . ')');
    }
    if (($file['size'] ?? 0) > UPLOAD_MAX_BYTES) {
        throw new RuntimeException('Image too large (max 5MB)');
    }
    if (!is_uploaded_file($file['tmp_name'] ?? '')) {
        throw new RuntimeException('Not an uploaded file');
    }

    $mime = mime_content_type($file['tmp_name']) ?: ($file['type'] ?? '');
    if (!isset(UPLOAD_ALLOWED_MIME[$mime])) {
        throw new RuntimeException('Unsupported image type (' . htmlspecialchars($mime) . ')');
    }
    $ext = UPLOAD_ALLOWED_MIME[$mime];

    $subdir = preg_replace('/[^a-z0-9_-]/', '', strtolower($subdir)) ?: 'misc';
    $dir    = uploads_base_dir() . '/' . $subdir;
    if (!is_dir($dir)) {
        if (!@mkdir($dir, 0777, true) && !is_dir($dir)) {
            throw new RuntimeException('Cannot create upload directory: ' . $dir);
        }
        @chmod($dir, 0777);
    }
    if (!is_writable($dir)) {
        // Apache runs as its own user under XAMPP; this is the usual first-run failure.
        $perms  = substr(sprintf('%o', @fileperms($dir) ?: 0), -4);
        $owner  = function_exists('posix_getpwuid') && @fileowner($dir) !== false
                  ? (posix_getpwuid(fileowner($dir))['name'] ?? '?') : '?';
        $apache = function_exists('posix_getpwuid') ? (posix_getpwuid(posix_geteuid())['name'] ?? '?') : '?';
        throw new RuntimeException(
            "Upload directory is not writable. Path: $dir · perms: $perms · owner: $owner · apache user: $apache. " .
            "Fix on macOS XAMPP: `chmod 777 " . $dir . "`"
        );
    }

    $clean = trim(strtolower(preg_replace('/[^a-z0-9]+/i', '-', $slug ?: $subdir)), '-') ?: $subdir;
    $name  = $clean . '-' . substr(bin2hex(random_bytes(6)), 0, 8) . '.' . $ext;
    $dest  = $dir . '/' . $name;

    if (!@move_uploaded_file($file['tmp_name'], $dest)) {
        $last = error_get_last();
        throw new RuntimeException("Could not save uploaded image to $dest — " . ($last['message'] ?? 'unknown error'));
    }
    @chmod($dest, 0644);

    return 'uploads/' . $subdir . '/' . $name;
}

/** Delete a previously stored image. Ignores anything outside the uploads tree. */
function delete_uploaded_image(?string $relUrl): void {
    if (!$relUrl || !str_starts_with($relUrl, 'uploads/')) return;
    if (str_contains($relUrl, '..')) return;
    $path = dirname(__DIR__) . '/admin/' . $relUrl;
    if (is_file($path)) @unlink($path);
}
