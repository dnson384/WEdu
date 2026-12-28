import secrets
from collections.abc import Awaitable, Callable

from fastapi import Header, HTTPException, status

INTERNAL_API_KEY_HEADER = "X-Internal-Api-Key"


def require_internal_api_key(
    expected_key: str,
) -> Callable[[str | None], Awaitable[None]]:
    async def dependency(
        x_internal_api_key: str | None = Header(
            default=None, alias=INTERNAL_API_KEY_HEADER
        ),
    ) -> None:
        if x_internal_api_key is None or not secrets.compare_digest(
            x_internal_api_key, expected_key
        ):
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Unauthorized",
            )

    return dependency
