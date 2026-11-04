from enum import StrEnum


class MediaType(StrEnum):
    MOVIE = "movie"
    TV = "tv"
    ANIMATION = "animation"


class WatchStatus(StrEnum):
    UNWATCHED = "UNWATCHED"
    WATCHED = "WATCHED"
    WATCHLIST = "WATCHLIST"


class Operation(StrEnum):
    CREATE = "create"
    APPEND = "append"
    REFINE = "refine"
    REBUILD = "rebuild"


class JobStatus(StrEnum):
    PENDING = "PENDING"
    RUNNING = "RUNNING"
    READY = "READY"
    FAILED = "FAILED"
    APPLIED = "APPLIED"
    CANCELLED = "CANCELLED"


class RevisionOp(StrEnum):
    CREATE = "CREATE"
    APPEND = "APPEND"
    REFINE = "REFINE"
    REBUILD = "REBUILD"
    RESTORE = "RESTORE"
    MANUAL = "MANUAL"


class AddedBy(StrEnum):
    LLM = "LLM"
    USER = "USER"


class DataOrigin(StrEnum):
    DEMO = "demo"
    REAL = "real"


class CollectionStatus(StrEnum):
    ACTIVE = "ACTIVE"
    ARCHIVED = "ARCHIVED"


class Reliability(StrEnum):
    CONFIRMED = "CONFIRMED"
    STALE = "STALE"
    UNVERIFIED = "UNVERIFIED"
