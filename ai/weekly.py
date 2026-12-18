"""Weekly summaries receive aggregate counters only."""
import asyncio
import re

import httpx
from langchain_core.prompts import ChatPromptTemplate
from pydantic import BaseModel, ConfigDict, Field


class Totals(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    waiting: int = Field(ge=0)
    active: int = Field(ge=0)
    resolved: int = Field(ge=0)
    campaigns: int = Field(ge=0)
    completed: int = Field(ge=0)
    reached: int = Field(ge=0)
    clicks: int = Field(ge=0)


class Note(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)
    summary: str = Field(min_length=2, max_length=180)
    action: str = Field(min_length=2, max_length=150)


PROMPT = ChatPromptTemplate.from_messages([
    ("system", "你为团队撰写简短周报。返回 JSON。summary 只需将给出的事实连接成流畅的中文，"
               "保留工单状态和模拟营销状态，禁止发挥。action 只写一句可落实的工作建议，优先跟进待接单或处理中工单。"
               "两项均不得写数字、趋势、所有、全部。"),
    ("human", "事实：{facts}。请概括以上事实，营销活动必须写明是模拟。"),
])


def facts(totals):
    items = []
    if totals.waiting:
        items.append("有工单待接单")
    if totals.active:
        items.append("有工单正在处理")
    if totals.resolved:
        items.append("有工单已办结")
    if totals.campaigns > totals.completed:
        items.append("部分营销活动未执行或被驳回")
    if totals.completed:
        items.append("有营销活动已完成模拟")
        if totals.clicks:
            items.append("已记录模拟点击")
    return "。".join(items)


async def summarize(totals, factory):
    material = facts(totals)
    if not factory or not material:
        return None
    try:
        async with asyncio.timeout(30), httpx.AsyncClient(timeout=25) as client:
            model = factory(client).bind(temperature=0, max_tokens=200, response_format={
                "type": "json_schema", "json_schema": {"name": "weekly", "schema": Note.model_json_schema()}
            })
            response = await (PROMPT | model).ainvoke({"facts": material})
            note = Note.model_validate_json(response.text)
            if re.search(r"\d|%|同比|环比|增长|下降|销售额|转化率|全部|所有", note.summary + note.action):
                return None
        if any(term in note.summary and term not in material
               for term in ("工单", "营销", "待接单", "办结", "驳回", "点击")):
            return None
        if "营销" in note.summary and "模拟" not in note.summary:
            return None
        return note
    except Exception:
        # Java archives the verified totals with a deterministic summary instead.
        return None
