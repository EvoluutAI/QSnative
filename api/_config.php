<?php
// Local dev config. Do NOT commit real production credentials here.
return [
    'db' => [
        'host'     => '127.0.0.1',
        'port'     => 3306,
        'name'     => 'getquick_native',
        'user'     => 'root',
        'pass'     => '',
        'charset'  => 'utf8mb4',
    ],
    'token_ttl_seconds' => 60 * 60 * 24 * 30, // 30 days
    'cors_allow_origin' => '*',                // dev only — tighten for prod
];
