"""Демо-провайдер: подбирает из встроенного набора по ключевым словам, без внешних вызовов.

Отдаёт ответ в том же JSON-контракте, что и реальная модель, поэтому проходит ту же
валидацию. Подборка по смыслу примитивна — это заглушка для демонстрации потока.
"""

import json
import re
from datetime import date

from app.catalog.demo_data import DEMO_TITLES, DemoTitle
from app.domain.matching import normalize_title
from app.domain.types import MediaType, Operation
from app.llm.base import LlmRequest, SuggestRequest

# (шаблон в запросе, метка, вес)
_KEYWORDS: list[tuple[str, str, int]] = [
    (r"добр|тепл|уют|светл|feel.?good|warm|оптимист", "warm", 2),
    (r"бергман|bergman", "bergman", 3),
    (r"тарковск|tarkovsk", "tarkovsky", 3),
    (r"авторск|арт.?хаус|auteur", "auteur", 2),
    (r"канн|cannes|пальмов", "palme", 4),
    (r"киберпанк|cyberpunk|ghost in the shell|призрак в доспехах", "cyberpunk", 3),
    (r"сознани|идентичност|философ|consciousness|identity", "mind", 1),
    (r"фантастик|sci.?fi|космос", "scifi", 2),
    (r"мультфильм|анимац|аниме|animation|cartoon", "animation", 3),
    (r"семь|всей семьёй|всей семьей|дет[еия]|family|kids", "family", 2),
    (r"детектив|нуар|noir|расследован|mystery", "detective", 3),
    (r"недооценён|недооценен|underrated|малоизвестн", "underrated", 2),
    (r"американск|american|голливуд", "us", 1),
    (r"классик|classic", "classic", 1),
    (r"приключен|adventure", "adventure", 1),
    (r"комеди|comedy|смешн", "comedy", 1),
]

_TITLES: dict[str, str] = {
    "palme": "Победители Каннского фестиваля",
    "cyberpunk": "Киберпанк и вопросы сознания",
    "bergman": "Знакомство с Бергманом и Тарковским",
    "tarkovsky": "Знакомство с Бергманом и Тарковским",
    "auteur": "Классика авторского кино",
    "detective": "Детективы",
    "animation": "Мультфильмы для всей семьи",
    "family": "Мультфильмы для всей семьи",
    "scifi": "Научная фантастика с идеями",
    "warm": "Тёплое кино",
}

_DARK_REQUEST = re.compile(r"мрачн|тяжёл|тяжел|без драм|dark|grim")


def _norm_key(title: str, year: int | None) -> tuple[str, int | None]:
    return normalize_title(title), year


def _detect_years(text: str) -> tuple[int | None, int | None]:
    low = text.lower()
    if m := re.search(r"(\d0)\s*[–-]\s*(\d0)\s*-?\s*[хx]", low):
        return _decade(int(m.group(1)))[0], _decade(int(m.group(2)))[1]
    if m := re.search(r"\b(\d{4})\s*[–-]\s*(\d{4})\b", low):
        return int(m.group(1)), int(m.group(2))
    if m := re.search(r"последни[ехй]\s+(\d+)\s+лет", low):
        return date.today().year - int(m.group(1)), None
    if m := re.search(r"до\s+(\d{4})", low):
        return None, int(m.group(1)) - 1
    if m := re.search(r"\b(\d0)\s*-?\s*[хx]\b", low):
        return _decade(int(m.group(1)))
    return None, None


def _decade(two_digits: int) -> tuple[int, int]:
    base = 1900 + two_digits if two_digits >= 30 else 2000 + two_digits
    return base, base + 9


def _detect_tags(text: str) -> dict[str, int]:
    low = text.lower()
    tags: dict[str, int] = {}
    for pattern, tag, weight in _KEYWORDS:
        if re.search(pattern, low):
            tags[tag] = weight
    return tags


class DemoLlmProvider:
    name = "demo"
    is_demo = True

    def generate(self, request: LlmRequest) -> str:
        text = " ".join(filter(None, [request.prompt, request.instruction, request.constraints]))
        tags = _detect_tags(text)
        det_from, det_to = _detect_years(text)
        year_from = request.year_from or det_from
        year_to = request.year_to or det_to
        # Для уточнения «до 2000» ограничение берётся из инструкции.
        if request.instruction:
            i_from, i_to = _detect_years(request.instruction)
            year_from = year_from or i_from
            year_to = i_to or year_to
        avoid_dark = bool(_DARK_REQUEST.search(text.lower()))

        taken = {_norm_key(t.title, t.year) for t in (*request.existing, *request.excluded)}
        taken_titles = {normalize_title(t.title) for t in (*request.existing, *request.excluded)}
        avoided = {normalize_title(t) for t in request.avoid}

        scored: list[tuple[int, DemoTitle]] = []
        for d in DEMO_TITLES:
            if _norm_key(d.title, d.year) in taken or normalize_title(d.title) in taken_titles:
                continue
            if normalize_title(d.title) in avoided:
                continue
            if request.media_types and not _type_ok(d.media_type, request.media_types):
                continue
            if year_from and d.year < year_from:
                continue
            if year_to and d.year > year_to:
                continue
            if avoid_dark and "dark" in d.tags:
                continue
            score = sum(w for tag, w in tags.items() if tag in d.tags)
            if not tags:
                score = 1 if "classic" in d.tags else 0
            if score > 0:
                scored.append((score, d))

        scored.sort(key=lambda p: (-p[0], p[1].year, p[1].title))
        picked = [d for _, d in scored[: request.count]]
        if not picked:
            # Ничего не нашлось — честно возвращаем пустой результат невозможно по контракту,
            # поэтому берём классику в рамках ограничений.
            picked = [d for d in DEMO_TITLES if "classic" in d.tags][: max(1, request.count)]

        matched_labels = ", ".join(sorted(tags)) or "общая классика"
        result = {
            "collection": {
                "title": _collection_title(tags),
                "description": f"Демо-подборка по запросу: {request.prompt.strip()[:200]}",
            },
            "recommendations": [
                {
                    "title": d.title,
                    "original_title": d.original_title,
                    "release_year": d.year,
                    "media_type": d.media_type.value,
                    "relevance_score": max(50, 95 - i * 2),
                    "reason": (
                        f"Демо-режим: подобрано по меткам «{matched_labels}», "
                        "это не семантический подбор LLM."
                    ),
                    "match_tags": sorted(d.tags)[:3],
                }
                for i, d in enumerate(picked)
            ],
            "interpreted_criteria": {
                "media_types": [m.value for m in request.media_types],
                "year_from": year_from,
                "year_to": year_to,
                "moods": [t for t in tags if t in ("warm",)],
                "themes": [t for t in tags if t not in ("warm", "us")],
                "excluded_traits": ["dark"] if avoid_dark else [],
            },
            "removals": self._removals(request, year_from, year_to, avoid_dark),
            "result_status": "success",
        }
        return json.dumps(result, ensure_ascii=False)

    def suggest(self, request: SuggestRequest) -> str:
        """Демо-подсказки: готовые направления уточнения, без обращения к модели."""
        query = request.query.strip()
        if request.operation == Operation.CREATE:
            base = query or "Что-нибудь на вечер"
            pool = [
                f"{base}, только классика до 1990 года"
                if query
                else "Классика, которую стоит увидеть",
                f"{base}, но без мрачных сюжетов" if query else "Тёплое кино для всей семьи",
                f"{base}, авторское кино" if query else "Авторское кино с сильной атмосферой",
                f"{base}, из европейского кино" if query else "Фантастика с идеями",
                f"{base}, ограничиться фильмами" if query else "Детективы и нуар",
                f"{base}, за последние 10 лет" if query else "Недооценённые фильмы",
            ]
        elif request.operation == Operation.REFINE:
            pool = [
                "только до 2000 года",
                "без мрачных сюжетов",
                "только фильмы, без сериалов",
                "поменьше американского кино",
                "что-нибудь покороче",
                "поавторскее",
            ]
        else:
            pool = [
                "ещё классики",
                "что-нибудь посвежее",
                "из европейского кино",
                "менее известное",
                "тёплое и лёгкое",
                "авторское кино",
            ]
        picked = [t for t in pool if t.strip().lower() != query.lower()][: request.count]
        return json.dumps({"suggestions": picked}, ensure_ascii=False)

    def _removals(
        self,
        request: LlmRequest,
        year_from: int | None,
        year_to: int | None,
        avoid_dark: bool,
    ) -> list[dict]:
        if request.operation not in (Operation.REFINE, Operation.REBUILD):
            return []
        by_key = {(normalize_title(d.title), d.year): d for d in DEMO_TITLES}
        out = []
        for known in request.existing:
            if known.pinned:
                continue
            d = by_key.get(_norm_key(known.title, known.year))
            if d is None or known.year is None:
                continue
            reason = None
            if avoid_dark and "dark" in d.tags:
                reason = "Мрачнее, чем просит уточнённый запрос"
            elif year_to and request.instruction and known.year > year_to:
                reason = f"Вышло после {year_to} года"
            elif year_from and request.instruction and known.year < year_from:
                reason = f"Вышло до {year_from} года"
            if reason:
                out.append({"title": known.title, "year": known.year, "reason": reason})
        return out


def _type_ok(actual: MediaType, wanted: tuple[MediaType, ...]) -> bool:
    return actual in wanted


def _collection_title(tags: dict[str, int]) -> str:
    for tag in (
        "palme",
        "cyberpunk",
        "bergman",
        "tarkovsky",
        "auteur",
        "detective",
        "animation",
        "family",
        "scifi",
        "warm",
    ):
        if tag in tags:
            return _TITLES[tag]
    return "Демо-подборка"
