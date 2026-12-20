#!/usr/bin/env python3
"""CI smoke test for the exact Freefall v1 session handshake used by Airfall."""

import asyncio
import json

import websockets


URI = "ws://127.0.0.1:8765/v1/session"
SESSION_CREATE = {
    "type": "session.create",
    "id": "airfall-ci-session-create",
    "session": None,
    "ts": 1.0,
    "data": {
        "client": "Airfall-CI/0.2",
        "modes": ["dry-run", "guide", "drive"],
        "mode": "dry-run",
        "platform": "linux",
        "input_backend": "android-accessibility",
        "capture": "screen",
        "confirmations": True,
        "drive_consent": False,
        "capabilities": [],
    },
}


async def main() -> None:
    last_error: Exception | None = None
    for _ in range(30):
        try:
            async with websockets.connect(URI, open_timeout=3, close_timeout=2) as socket:
                await socket.send(json.dumps(SESSION_CREATE))
                while True:
                    message = await asyncio.wait_for(socket.recv(), timeout=20)
                    if not isinstance(message, str):
                        continue
                    event = json.loads(message)
                    event_type = event.get("type")
                    if event_type == "error":
                        raise RuntimeError(f"Freefall rejected session.create: {event.get('data')}")
                    if event_type == "session.created":
                        data = event.get("data", {})
                        if not data.get("session") or not data.get("brain"):
                            raise RuntimeError(f"Incomplete session.created response: {event}")
                        print(
                            "Freefall v1 handshake passed: "
                            f"session={data['session']} brain={data['brain']}"
                        )
                        return
        except (OSError, TimeoutError, websockets.WebSocketException) as exc:
            last_error = exc
            await asyncio.sleep(1)
    raise RuntimeError(f"Freefall brain did not complete the session handshake: {last_error}")


if __name__ == "__main__":
    asyncio.run(main())
