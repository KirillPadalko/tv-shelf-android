"""Промпты LLM. Живут здесь, а не в HTTP-обработчиках."""

import json

from app.domain.types import Operation
from app.llm.base import LlmRequest
from app.schemas.llm_contract import LlmResult

SYSTEM_PROMPT = """\
Ты — кинокуратор. По свободному запросу пользователя ты составляешь тематическую подборку \
фильмов, сериалов и анимации и объясняешь, почему каждое произведение подходит.

Правила:
- Предлагай только реально существующие произведения. Не выдумывай названия.
- Смысл запроса важнее популярности: учитывай настроение, эпоху, тематику, стиль, награды и \
исключения («без…»). Совпадения одного жанра недостаточно.
- Для каждого произведения укажи точное название (лучше оригинальное или международное), год \
выхода и тип: movie, tv или animation.
- Не указывай рейтинги, ссылки на постеры, идентификаторы каталогов и награды как факты — эти \
данные сервер получит из каталога сам. Объясняй релевантность по существу, не ссылаясь на награды, \
в которых ты не уверен.
- Не повторяй произведения из списков «уже в коллекции» и «исключены пользователем».
- Строго соблюдай ограничения по годам, типу и количеству.
- Верни ТОЛЬКО один JSON-объект по схеме ниже, без пояснений и без Markdown.
- Тексты (название подборки, описание, причины) пиши на языке: {language}.

Схема JSON:
{schema}
"""


def build_system_prompt(language: str) -> str:
    schema = json.dumps(LlmResult.model_json_schema(), ensure_ascii=False)
    return SYSTEM_PROMPT.format(language=language, schema=schema)


def _titles(items: tuple) -> str:
    if not items:
        return "—"
    return "; ".join(f"{t.title} ({t.year})" if t.year else t.title for t in items)


def build_user_prompt(req: LlmRequest) -> str:
    parts = [f"Операция: {req.operation.value}", f"Запрос пользователя: {req.prompt}"]
    if req.instruction:
        parts.append(f"Инструкция уточнения: {req.instruction}")
    parts.append(f"Сколько новых произведений нужно: до {req.count}")
    if req.media_types:
        parts.append("Типы: " + ", ".join(t.value for t in req.media_types))
    if req.year_from or req.year_to:
        parts.append(f"Годы выпуска: {req.year_from or '…'}–{req.year_to or '…'}")
    if req.constraints:
        parts.append(f"Дополнительные ограничения: {req.constraints}")
    parts.append(f"Уже в коллекции (не повторять): {_titles(req.existing)}")
    parts.append(f"Исключены пользователем (не предлагать): {_titles(req.excluded)}")
    if req.avoid:
        parts.append("Не удалось подтвердить в каталоге, предложи другие: " + "; ".join(req.avoid))
    if req.operation in (Operation.REFINE, Operation.REBUILD):
        parts.append(
            "Если из-за уточнения часть существующих произведений перестала подходить, "
            "перечисли их в поле removals с причиной. Не предлагай убрать закреплённые: "
            + _titles(tuple(t for t in req.existing if t.pinned))
        )
    if req.validation_error:
        parts.append(
            "Предыдущий ответ не прошёл проверку, исправь и верни корректный JSON. "
            f"Ошибка: {req.validation_error}"
        )
    return "\n".join(parts)
