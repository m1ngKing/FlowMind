"""本地售后问答。仅显式启用 model 模式时才向模型服务发送问题。"""
import os
from typing import TypedDict

from fastapi import FastAPI, HTTPException
from langchain_core.output_parsers import StrOutputParser
from langchain_core.prompts import ChatPromptTemplate
from langgraph.graph import START, END, StateGraph
from pydantic import BaseModel, StringConstraints
from typing import Annotated

app = FastAPI(title="FlowMind AI")
POLICIES = [
    (("退货", "退款", "退换"), "退货政策 §1", "签收后 7 天内，商品及配件完好且未影响二次销售，可在订单详情中申请退货。"),
    (("发货", "物流", "快递"), "物流说明 §2", "现货商品通常在付款后 48 小时内发出，预售商品以商品页标注的时间为准。"),
    (("发票", "开票"), "发票指南 §3", "订单完成后，请在订单详情中选择「申请开票」，填写抬头和接收邮箱。"),
]
prompt = ChatPromptTemplate.from_messages([
    ("system", "你是客服。只根据以下示例条款回答，不承诺已执行任何操作。依据不足时建议联系人工客服。条款：{policy}"),
    ("human", "{message}"),
])


class Request(BaseModel):
    message: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=500)]


class State(TypedDict, total=False):
    message: str
    source: str
    policy: str
    reply: str
    mode: str
    steps: list[dict[str, str]]


def lookup(state: State):
    hits = [(name, text) for keys, name, text in POLICIES if any(k in state["message"] for k in keys)]
    return {"source": "、".join(name for name, _ in hits),
            "policy": "\n".join(text for _, text in hits),
            "steps": [{"name": "检索示例知识库", "detail": f"关键词匹配到 {len(hits)} 条政策"}]}


def answer(state: State):
    use_model = os.getenv("FLOWMIND_MODE") == "model"
    if use_model:
        from langchain_openai import ChatOpenAI
        model = ChatOpenAI(model=os.environ["FLOWMIND_MODEL"], api_key=os.environ["FLOWMIND_KEY"],
                           base_url=os.environ["FLOWMIND_URL"], timeout=20, max_retries=0)
        reply = (prompt | model | StrOutputParser()).invoke(state)
        if not reply.strip():
            raise ValueError("Empty model response")
    else:
        reply = state["policy"]
    return {"reply": reply, "mode": "model" if use_model else "demo",
            "steps": state["steps"] + [{"name": "生成答复", "detail": "LangChain 模型调用" if use_model else "直接引用条款，未调用大模型"}]}


def fallback(state: State):
    return {"reply": "示例知识库里没有对应条款。请补充问题，或联系人工客服核实。",
            "mode": "demo", "steps": state["steps"] + [{"name": "建议人工核实", "detail": "未命中条款，停止自动回答"}]}


builder = StateGraph(State)
builder.add_node("lookup", lookup)
builder.add_node("answer", answer)
builder.add_node("fallback", fallback)
builder.add_edge(START, "lookup")
builder.add_conditional_edges("lookup", lambda s: "answer" if s["source"] else "fallback",
                              ["answer", "fallback"])
builder.add_edge("answer", END)
builder.add_edge("fallback", END)
graph = builder.compile()


@app.post("/support")
def support(request: Request):
    try:
        result = graph.invoke({"message": request.message})
    except Exception as exc:
        raise HTTPException(502, "Workflow failed") from exc
    return {k: result[k] for k in ("reply", "mode", "source", "steps")}
