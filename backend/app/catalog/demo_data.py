"""Встроенный демо-набор: реальные произведения с корректными названиями и годами.

Это НЕ подтверждённые внешним каталогом данные: у записей нет постеров, рейтингов,
синопсисов и идентификаторов TMDB. Они используются только в демо-режиме и помечаются
`verified = False`, `source = "demo"`.
"""

from dataclasses import dataclass

from app.domain.types import MediaType

M, T, A = MediaType.MOVIE, MediaType.TV, MediaType.ANIMATION


@dataclass(frozen=True)
class DemoTitle:
    title: str
    year: int
    media_type: MediaType
    genres: tuple[str, ...]
    tags: frozenset[str]
    original_title: str | None = None


def _t(
    title: str,
    year: int,
    mt: MediaType,
    genres: str,
    tags: str,
    original: str | None = None,
) -> DemoTitle:
    return DemoTitle(title, year, mt, tuple(genres.split(",")), frozenset(tags.split()), original)


DEMO_TITLES: tuple[DemoTitle, ...] = (
    # Тёплое американское кино 80–90-х
    _t("Groundhog Day", 1993, M, "Comedy,Fantasy,Romance", "warm comedy romance us classic"),
    _t(
        "Back to the Future",
        1985,
        M,
        "Adventure,Comedy,Science Fiction",
        "warm adventure comedy us scifi classic",
    ),
    _t(
        "The Princess Bride",
        1987,
        M,
        "Adventure,Fantasy,Comedy,Romance",
        "warm adventure comedy romance us",
    ),
    _t("Big", 1988, M, "Comedy,Fantasy", "warm comedy us"),
    _t("Ferris Bueller's Day Off", 1986, M, "Comedy", "warm comedy us"),
    _t("Home Alone", 1990, M, "Comedy,Family", "warm family comedy us"),
    _t("Mrs. Doubtfire", 1993, M, "Comedy,Family", "warm family comedy us"),
    _t("Field of Dreams", 1989, M, "Drama,Fantasy", "warm us"),
    _t("When Harry Met Sally...", 1989, M, "Romance,Comedy", "warm romance comedy us"),
    _t("Sleepless in Seattle", 1993, M, "Romance,Comedy,Drama", "warm romance us"),
    _t("Jumanji", 1995, M, "Adventure,Fantasy,Family", "warm adventure family us"),
    _t("The Goonies", 1985, M, "Adventure,Comedy,Family", "warm adventure family comedy us"),
    _t("Ghostbusters", 1984, M, "Comedy,Fantasy", "warm comedy us"),
    _t(
        "E.T. the Extra-Terrestrial",
        1982,
        M,
        "Science Fiction,Family,Adventure",
        "warm family scifi us classic",
    ),
    _t("Matilda", 1996, M, "Family,Fantasy,Comedy", "warm family us"),
    _t("Splash", 1984, M, "Comedy,Romance,Fantasy", "warm romance comedy us"),
    # Бергман
    _t(
        "The Seventh Seal",
        1957,
        M,
        "Drama,Fantasy",
        "auteur bergman classic dark",
        "Det sjunde inseglet",
    ),
    _t("Wild Strawberries", 1957, M, "Drama", "auteur bergman classic", "Smultronstället"),
    _t("Persona", 1966, M, "Drama", "auteur bergman classic mind"),
    _t("Fanny and Alexander", 1982, M, "Drama,Fantasy", "auteur bergman", "Fanny och Alexander"),
    _t("Cries and Whispers", 1972, M, "Drama", "auteur bergman dark", "Viskningar och rop"),
    # Тарковский
    _t(
        "Ivan's Childhood", 1962, M, "Drama,War", "auteur tarkovsky classic dark", "Иваново детство"
    ),
    _t("Andrei Rublev", 1966, M, "Drama,History", "auteur tarkovsky classic", "Андрей Рублёв"),
    _t(
        "Solaris",
        1972,
        M,
        "Science Fiction,Drama",
        "auteur tarkovsky scifi mind classic",
        "Солярис",
    ),
    _t("Mirror", 1975, M, "Drama", "auteur tarkovsky classic", "Зеркало"),
    _t(
        "Stalker",
        1979,
        M,
        "Science Fiction,Drama",
        "auteur tarkovsky scifi mind classic",
        "Сталкер",
    ),
    _t("Nostalghia", 1983, M, "Drama", "auteur tarkovsky", "Ностальгия"),
    _t("The Sacrifice", 1986, M, "Drama", "auteur tarkovsky", "Offret"),
    # Киберпанк, сознание, идентичность
    _t(
        "Ghost in the Shell",
        1995,
        A,
        "Animation,Science Fiction,Action",
        "cyberpunk mind anime scifi",
        "攻殻機動隊",
    ),
    _t("Akira", 1988, A, "Animation,Science Fiction,Action", "cyberpunk anime scifi", "アキラ"),
    _t("Paprika", 2006, A, "Animation,Science Fiction,Mystery", "anime mind scifi", "パプリカ"),
    _t(
        "Perfect Blue",
        1997,
        A,
        "Animation,Thriller,Mystery",
        "anime mind thriller dark",
        "パーフェクトブルー",
    ),
    _t("Blade Runner", 1982, M, "Science Fiction,Drama", "cyberpunk mind scifi classic"),
    _t("Blade Runner 2049", 2017, M, "Science Fiction,Drama", "cyberpunk mind scifi"),
    _t("The Matrix", 1999, M, "Science Fiction,Action", "cyberpunk mind scifi"),
    _t("Ex Machina", 2014, M, "Science Fiction,Thriller", "mind scifi thriller"),
    _t("Her", 2013, M, "Science Fiction,Romance,Drama", "mind scifi romance"),
    _t("Dark City", 1998, M, "Science Fiction,Mystery,Thriller", "cyberpunk mind scifi thriller"),
    _t("eXistenZ", 1999, M, "Science Fiction,Thriller", "cyberpunk mind scifi"),
    _t(
        "Serial Experiments Lain",
        1998,
        A,
        "Animation,Science Fiction,Mystery",
        "cyberpunk mind anime scifi",
    ),
    # Научная фантастика с идеями
    _t("Arrival", 2016, M, "Science Fiction,Drama", "scifi mind"),
    _t("Moon", 2009, M, "Science Fiction,Drama", "scifi mind"),
    _t("Primer", 2004, M, "Science Fiction,Thriller", "scifi mind"),
    _t("2001: A Space Odyssey", 1968, M, "Science Fiction,Adventure", "scifi mind classic"),
    _t("Contact", 1997, M, "Science Fiction,Drama", "scifi mind"),
    _t("Gattaca", 1997, M, "Science Fiction,Thriller,Drama", "scifi mind"),
    _t("Annihilation", 2018, M, "Science Fiction,Horror,Mystery", "scifi mind dark"),
    _t("The Man from Earth", 2007, M, "Science Fiction,Drama", "scifi mind"),
    _t("Interstellar", 2014, M, "Science Fiction,Adventure,Drama", "scifi mind"),
    _t("Children of Men", 2006, M, "Science Fiction,Drama,Thriller", "scifi dark"),
    # Мультфильмы для семьи
    _t(
        "Spirited Away",
        2001,
        A,
        "Animation,Family,Fantasy",
        "animation family warm anime",
        "千と千尋の神隠し",
    ),
    _t(
        "My Neighbor Totoro",
        1988,
        A,
        "Animation,Family,Fantasy",
        "animation family warm anime",
        "となりのトトロ",
    ),
    _t(
        "Kiki's Delivery Service",
        1989,
        A,
        "Animation,Family,Fantasy",
        "animation family warm anime",
        "魔女の宅急便",
    ),
    _t(
        "Howl's Moving Castle",
        2004,
        A,
        "Animation,Fantasy,Adventure",
        "animation family warm anime",
        "ハウルの動く城",
    ),
    _t("Coco", 2017, A, "Animation,Family,Fantasy", "animation family warm"),
    _t("Up", 2009, A, "Animation,Family,Adventure", "animation family warm"),
    _t("Finding Nemo", 2003, A, "Animation,Family,Adventure", "animation family warm"),
    _t("The Lion King", 1994, A, "Animation,Family,Drama", "animation family classic"),
    _t("Toy Story", 1995, A, "Animation,Family,Comedy", "animation family warm classic"),
    _t("Ratatouille", 2007, A, "Animation,Family,Comedy", "animation family warm"),
    _t("WALL·E", 2008, A, "Animation,Family,Science Fiction", "animation family scifi warm"),
    _t("Inside Out", 2015, A, "Animation,Family,Comedy", "animation family warm"),
    _t(
        "How to Train Your Dragon",
        2010,
        A,
        "Animation,Family,Fantasy",
        "animation family adventure warm",
    ),
    # Недооценённые американские детективы 90-х
    _t("Devil in a Blue Dress", 1995, M, "Crime,Mystery,Thriller", "detective us underrated"),
    _t("Red Rock West", 1993, M, "Crime,Thriller", "detective us underrated"),
    _t("Cop Land", 1997, M, "Crime,Drama,Thriller", "detective us underrated"),
    _t("The Last Seduction", 1994, M, "Crime,Thriller", "detective us underrated"),
    _t("Bound", 1996, M, "Crime,Thriller,Romance", "detective us underrated"),
    _t("Lone Star", 1996, M, "Drama,Mystery,Crime", "detective us underrated"),
    _t("L.A. Confidential", 1997, M, "Crime,Mystery,Thriller", "detective us classic"),
    _t("Miller's Crossing", 1990, M, "Crime,Drama,Thriller", "detective us"),
    _t("Se7en", 1995, M, "Crime,Mystery,Thriller", "detective us thriller dark"),
    _t("The Usual Suspects", 1995, M, "Crime,Mystery,Thriller", "detective us thriller"),
    # Каннский фестиваль, «Золотая пальмовая ветвь»
    _t("The Wind That Shakes the Barley", 2006, M, "Drama,History,War", "palme"),
    _t("4 Months, 3 Weeks and 2 Days", 2007, M, "Drama", "palme"),
    _t("The Class", 2008, M, "Drama", "palme", "Entre les murs"),
    _t("The White Ribbon", 2009, M, "Drama,Mystery", "palme", "Das weiße Band"),
    _t("Uncle Boonmee Who Can Recall His Past Lives", 2010, M, "Drama,Fantasy", "palme"),
    _t("The Tree of Life", 2011, M, "Drama,Fantasy", "palme"),
    _t("Amour", 2012, M, "Drama,Romance", "palme"),
    _t("Blue Is the Warmest Colour", 2013, M, "Drama,Romance", "palme", "La Vie d'Adèle"),
    _t("Winter Sleep", 2014, M, "Drama", "palme", "Kış Uykusu"),
    _t("Dheepan", 2015, M, "Drama,Crime", "palme"),
    _t("I, Daniel Blake", 2016, M, "Drama", "palme"),
    _t("The Square", 2017, M, "Drama,Comedy", "palme"),
    _t("Shoplifters", 2018, M, "Drama,Crime", "palme", "万引き家族"),
    _t("Parasite", 2019, M, "Comedy,Thriller,Drama", "palme", "기생충"),
    _t("Titane", 2021, M, "Drama,Horror,Thriller", "palme dark"),
    _t("Triangle of Sadness", 2022, M, "Comedy,Drama", "palme"),
    _t("Anatomy of a Fall", 2023, M, "Drama,Crime,Mystery", "palme", "Anatomie d'une chute"),
    _t("Anora", 2024, M, "Drama,Comedy,Romance", "palme"),
    # Сериалы
    _t("Twin Peaks", 1990, T, "Drama,Mystery,Crime", "detective us dark"),
    _t(
        "Cowboy Bebop",
        1998,
        A,
        "Animation,Science Fiction,Action",
        "anime scifi cyberpunk",
        "カウボーイビバップ",
    ),
    _t("Black Mirror", 2011, T, "Science Fiction,Drama,Thriller", "scifi mind dark"),
    _t("Severance", 2022, T, "Science Fiction,Drama,Thriller", "scifi mind thriller"),
)
