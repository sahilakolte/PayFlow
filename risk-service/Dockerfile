FROM python:3.14-slim AS dependencies
WORKDIR /build
COPY requirements.txt .
RUN python -m venv /opt/venv && /opt/venv/bin/pip install --no-cache-dir -r requirements.txt

FROM dependencies AS test
WORKDIR /app
COPY requirements*.txt ./
RUN /opt/venv/bin/pip install --no-cache-dir -r requirements-test.txt
COPY app.py scoring.py ./
COPY tests ./tests
ENTRYPOINT ["/opt/venv/bin/python", "-m", "pytest"]

FROM python:3.14-slim
ARG APP_VERSION=dev
ENV APP_VERSION=${APP_VERSION} PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1
WORKDIR /app
COPY --from=dependencies /opt/venv /opt/venv
COPY app.py scoring.py ./
USER 10001:10001
EXPOSE 5000
CMD ["/opt/venv/bin/uvicorn", "app:app", "--host", "0.0.0.0", "--port", "5000", "--no-access-log"]
