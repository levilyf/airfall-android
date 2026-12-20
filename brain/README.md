# Airfall brain host

This folder contains an optional remote deployment for the upstream Freefall Python brain. For the no-hosting MVP, use the Termux scripts in `../termux/` to run the brain locally on the same Android phone.

## Requirements

- A Linux server or VM with Docker Compose v2.
- A domain whose DNS points to that server.
- TCP ports 80 and 443 reachable from the internet.
- An API key for the provider selected in `.env`.

## Deploy

1. Copy `brain/.env.example` to `brain/.env`.
2. Set `AIRFALL_DOMAIN` to your DNS name.
3. Set `AIRFALL_BRAIN_TOKEN` to a long random secret (at least 32 random bytes).
4. Set `OPENROUTER_API_KEY` or edit `brain/docker-compose.yml` for another provider.
5. From the repository root run `docker compose -f brain/docker-compose.yml up -d --build`.
6. In Airfall, enter `wss://YOUR_DOMAIN/v1/session` and the same bearer token.

Caddy obtains and renews the TLS certificate automatically. Keep the brain service private; only Caddy publishes ports. Do not remove the bearer-token check.

## Model configuration

The default is an OpenRouter model. Change `FREEFALL_PROVIDER` and provide the matching environment variable for the chosen provider. Freefall's supported provider and key environment names are documented upstream.

The brain is pinned to upstream Freefall commit `67d375713405aab12cea4bc5eadab121d822af71` for reproducible builds. The upstream source and its MIT license are fetched into the container during image build.

## Safety

Airfall creates sessions in Dry Run by default. Drive is an explicit user choice; Guide never acts. The Freefall safety gate remains active and its confirmations are shown in Airfall. This deployment enables Freefall's remote-client Drive permission, so never expose it without the WSS proxy token. Treat screen frames as sensitive data.

## Limits

This host is not deployed by this repository. You need a reachable Linux server and domain. The client currently speaks Freefall v1 using Linux-compatible keyboard semantics because upstream's platform enum does not include Android yet. Android-specific planner and Accessibility semantics still need deeper upstream integration.
