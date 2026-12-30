FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /app

COPY simulator/topology_sim.py /app/topology_sim.py
COPY simulator/topology_bench.py /app/topology_bench.py

ENTRYPOINT ["python", "/app/topology_sim.py"]
CMD ["--dry-run"]
