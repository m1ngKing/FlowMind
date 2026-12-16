"""Standalone read-only MCP server. No credentials, database or network access."""
from mcp.server.fastmcp import FastMCP

server = FastMCP("FlowMind Service Desk")


@server.tool()
def service_guide() -> str:
    """Return the preparation checklist for a simulated support request."""
    return ("售后材料清单（本机演示）\n"
            "1. 准备本人订单号，核对商品名称。\n"
            "2. 写明问题、发生时间和希望的处理方式。\n"
            "3. 留存商品及包装照片，勿在聊天中填写密码或验证码。\n"
            "发送「申请售后」和订单号，再核对并确认工单。此处仅记录本地申请，不会接通真人或办理退款。")


if __name__ == "__main__":
    server.run(transport="stdio")
