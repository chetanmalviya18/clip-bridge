-- Creates the second isolated database for clip-vault-service inside the shared Postgres 16 container.
-- clipbridge_devices is already created via POSTGRES_DB in docker-compose.yml.
SELECT 'CREATE DATABASE clipbridge_vault'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'clipbridge_vault')\gexec
