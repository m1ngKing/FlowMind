"""Plan a single read or draft. Only the authenticated Java service can access orders."""
import asyncio
import re
import sys
from pathlib import Path
from time import perf_counter
from typing import TypedDict
from uuid import UUID

import httpx
from langgraph.graph import START, END, StateGraph
from pydantic import BaseModel, Field

DESCRIPTIONS = {
    "get_order": "查看本人的订单商品、金额和状态。",
    "track_shipment": "查询本人订单的物流、快递进度和运单号。",
    "prepare_ticket": "准备本人订单的售后工单草稿，需要本人另行确认，不提交工单。",
    "service_guide": "通过 MCP 查看售后申请材料清单及人工处理说明。",
    "knowledge": "通过企业知识库回答政策、发货时间等一般问题。",
}
ORDER_TOOLS = {"get_order", "track_shipment", "prepare_ticket"}


def schema(name):
    fields = {"order_number": {"type": "string", "description": "原文中的 FM 订单号，未提供时省略"}} if name in ORDER_TOOLS else {}
    return {"type": "function", "function": {"name": name, "description": DESCRIPTIONS[name],
            "parameters": {"type": "object", "properties": fields, "additionalProperties": False}}}


class Inquiry(BaseModel):
    run_id: UUID
    message: str = Field(min_length=1, max_length=500)
    previous: str = ""
    number: str = ""


class State(TypedDict, total=False):
    inquiry: Inquiry
    tool: str
    method: str
    tokens: int | None
    allowed: list[str]
    guide: str
    guide_ms: int


def classify(state: State):
    q = state["inquiry"]
    text = re.sub(r"\s+", "", q.message)
    order = re.search(r"FM[0-9A-F]{8}(?![a-zA-Z0-9])", text, re.I)
    hint = "knowledge"
    options = []
    if (re.search("不要|不想|别帮|取消|不用|暂不|不需要", text) and re.search("工单|售后|退货|退款|人工|真人", text)) or (
            q.previous in ("prepare_ticket", "handoff", "review_order") and re.fullmatch(r"(算了|先不办了|取消|不用了|不需要了)[。！]*", text)):
        return {"tool": "dismiss", "method": "取消意向", "tokens": 0, "allowed": []}
    if re.search(r"转.{0,3}人工|人工(客服|服务|核实|处理|复核)|真人客服|找人工|^人工[！。]?$", text) and not re.search("转人工.{0,6}(材料|资料|流程)|(?:怎么|如何).{0,4}转人工", text):
        return {"tool": "handoff", "method": "请求人工核实", "tokens": 0, "allowed": []}
    if ((q.number or order or re.search("我的订单|这单|这笔订单", text)) and
            re.search("能.{0,4}退|可以.{0,4}退|符合.{0,5}退|退货资格", text)) or (
            order and q.previous == "review_order" and re.fullmatch(r"(?:订单号?[是为：:]?)?FM[0-9A-F]{8}[。！]?", text, re.I)):
        return {"tool": "review_order", "method": "订单退货资格待核实", "tokens": 0, "allowed": []}
    if re.search(r"(?:售后|工单|转人工).{0,9}(?:材料|资料|准备|流程|怎么|如何)|(?:怎么|如何).{0,6}(?:申请售后|提交工单)|人工客服|转人工", text):
        hint = "service_guide"
    elif q.previous == "prepare_ticket" and re.search("材料|资料|要准备", text):
        hint = "service_guide"
    elif re.search(r"(申请|发起|办理|我要|帮我|提交|创建|开个|建个|想要|需要|想).{0,7}(售后|工单|换货|退货|退款|维修)|^售后$|售后工单", text):
        hint = "prepare_ticket"
    elif re.search(r"物流|快递|包裹|运单|发货|到哪|签收|送到|配送|在路上|派送|到货|收货|没到|没收到", text):
        if order or q.number or re.search("查|我的|这单|哪|进度|跟踪|签收了吗|还没|包裹|运单|没到|没收到", text) or text in ("物流", "快递"):
            hint = "track_shipment"
    elif order and q.previous in ORDER_TOOLS and re.fullmatch(r"(?:订单号?[是为：:]?)?FM[0-9A-F]{8}[。！]?", text, re.I):
        hint = q.previous
    elif order or re.search(r"查.{0,4}订单|我的订单|订单(详情|状态|价格|信息|金额)|买了什么|这单|这笔订单|^订单$", text):
        hint = "get_order"
    elif q.number and re.search("多少钱|多少元|什么商品|付款|价格", text):
        hint = "get_order"

    if hint in ORDER_TOOLS:
        options = ["get_order", "track_shipment"]
        if hint == "prepare_ticket":
            options.append("prepare_ticket")
    elif hint == "service_guide":
        options = ["service_guide", "knowledge"]
    elif re.search("我买的|我下单|我的货|帮我看看|我订的|我的商品|我付了|钱扣了|催一下|催单", text):
        # Indirect questions may require semantic routing. Never allow drafts here.
        options = ["get_order", "track_shipment", "service_guide", "knowledge"]
    return {"tool": hint, "method": "本地意图规则", "tokens": 0, "allowed": options}


async def select(state: State, config):
    q = state["inquiry"]
    allowed = state["allowed"]
    make_model = config["configurable"].get("model_factory")
    if not make_model or not allowed:
        return {}
    try:
        async with asyncio.timeout(12), httpx.AsyncClient(timeout=10) as client:
            planner = make_model(client).bind_tools([schema(k) for k in allowed], tool_choice="required",
                                                     max_tokens=96, temperature=0)
            response = await planner.ainvoke([
                ("system", "根据当前问题选择一个工具。不要编造订单号。仅当用户只补充订单号时沿用上轮工具。申请售后用 prepare_ticket。"),
                ("human", f"上轮工具：{q.previous or '无'}\n当前问题：{q.message}")])
        usage = (response.usage_metadata or {}).get("total_tokens")
        calls = response.tool_calls
        chosen = calls[0]["name"] if len(calls) == 1 else ""
        hint = state["tool"]
        # Do not reinterpret an explicit action or a pending clarification.
        if chosen in allowed and (chosen == hint or hint == "knowledge" or (
                hint == "get_order" and not q.previous and chosen == "track_shipment"
                and not re.search("金额|商品|详情|订单状态|查.{0,3}订单", q.message))):
            return {"tool": chosen, "method": "LangChain · Function Calling", "tokens": usage}
        return {"method": "工具选择校验回退", "tokens": usage}
    except Exception:
        return {"method": "模型选路不可用，使用本地规则", "tokens": None}


async def fetch_guide():
    from mcp import ClientSession, StdioServerParameters
    from mcp.client.stdio import stdio_client
    params = StdioServerParameters(command=sys.executable, args=["-X", "utf8", str(Path(__file__).with_name("service_mcp.py"))])
    async with stdio_client(params) as (reader, writer):
        async with ClientSession(reader, writer) as session:
            await session.initialize()
            result = await session.call_tool("service_guide", {})
            if result.isError:
                raise RuntimeError("MCP tool unavailable")
            return "\n".join(item.text for item in result.content if item.type == "text")


async def guide(state: State):
    start = perf_counter()
    try:
        async with asyncio.timeout(15):
            text = await fetch_guide()
    except Exception:
        text = ""
    return {"guide": text, "guide_ms": int((perf_counter()-start)*1000)}


graph = StateGraph(State)
graph.add_node("classify", classify)
graph.add_node("select_tool", select)
graph.add_edge(START, "classify")
graph.add_edge("classify", "select_tool")
graph.add_node("guide", guide)
graph.add_conditional_edges("select_tool", lambda s: "guide" if s["tool"] == "service_guide" else END, ["guide", END])
graph.add_edge("guide", END)
planner = graph.compile()


async def plan(inquiry, factory=None):
    result = await planner.ainvoke({"inquiry": inquiry}, {"configurable": {"model_factory": factory}})
    return {key: result.get(key) for key in ("tool", "method", "tokens", "guide", "guide_ms")}
