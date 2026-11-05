from fastapi import APIRouter, Response

from app.api.deps import ContainerDep
from app.errors import AppError, not_found
from app.services.images import ImageNotFound, ImageUnavailable

# Публичный маршрут (вне /api/v1): картинки грузит библиотека изображений без наших заголовков.
router = APIRouter(tags=["images"])


@router.get("/images/{size}/{name}")
def get_image(size: str, name: str, c: ContainerDep) -> Response:
    try:
        image = c.images.get(size, name)
    except ImageNotFound:
        raise not_found("Изображение") from None
    except ImageUnavailable:
        raise AppError(502, "IMAGE_UPSTREAM_ERROR", "Не удалось получить изображение") from None
    return Response(
        content=image.content,
        media_type=image.content_type,
        # Имена файлов TMDB содержат хэш содержимого, поэтому кэшировать можно бессрочно.
        headers={"Cache-Control": "public, max-age=31536000, immutable"},
    )
