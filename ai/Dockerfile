FROM python:3.12-slim
WORKDIR /app/ai
ENV PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 HOME=/tmp
RUN apt-get update && apt-get install -y --no-install-recommends libgomp1 && rm -rf /var/lib/apt/lists/*
COPY requirements.txt .
RUN python -m pip install --no-cache-dir -r requirements.txt && python -m pip check
COPY *.py ./
USER 10001
CMD ["python","-m","uvicorn","main:app","--host","0.0.0.0","--port","18181","--no-access-log"]
