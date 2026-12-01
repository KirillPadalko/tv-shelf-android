from fastapi import APIRouter

from app.api.deps import ContainerDep, SessionDep, UserDep
from app.schemas.api import SuggestionRequest, SuggestionsOut

router = APIRouter(prefix="/suggestions", tags=["suggestions"])


@router.post("", response_model=SuggestionsOut)
def suggest(
    body: SuggestionRequest, c: ContainerDep, session: SessionDep, user: UserDep
) -> SuggestionsOut:
    """Варианты, как дополнить или уточнить запрос. Вызывается по кнопке, не на каждый символ."""
    suggestions = c.suggestions.suggest(
        session,
        user,
        operation=body.operation,
        query=body.query,
        count=body.count,
        collection_id=body.collection_id,
    )
    return SuggestionsOut(suggestions=suggestions, is_demo=c.suggestions.is_demo)
