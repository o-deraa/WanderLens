"""Request-budget and concurrency tests."""

from __future__ import annotations

import asyncio

import pytest

from app.services.ai.budget import RequestBudget, RequestBudgetExhausted


async def test_budget_counts_requests() -> None:
    budget = RequestBudget(max_requests=2, max_concurrency=1)
    async with budget:
        assert budget.used == 1
        assert budget.remaining == 1
    assert budget.exhausted() is False
    async with budget:
        pass
    assert budget.exhausted() is True


async def test_budget_raises_when_exhausted() -> None:
    budget = RequestBudget(max_requests=1, max_concurrency=1)
    await budget.acquire()
    budget.release()
    with pytest.raises(RequestBudgetExhausted):
        await budget.acquire()


async def test_concurrency_is_bounded() -> None:
    budget = RequestBudget(max_requests=10, max_concurrency=2)
    active = 0
    peak = 0

    async def worker() -> None:
        nonlocal active, peak
        async with budget:
            active += 1
            peak = max(peak, active)
            await asyncio.sleep(0.01)
            active -= 1

    await asyncio.gather(*(worker() for _ in range(6)))
    assert peak == 2
    assert budget.used == 6


@pytest.mark.parametrize(("requests_", "concurrency"), [(0, 1), (1, 0), (-1, 2)])
def test_invalid_budget_configuration_is_rejected(requests_: int, concurrency: int) -> None:
    with pytest.raises(ValueError):
        RequestBudget(max_requests=requests_, max_concurrency=concurrency)
