# The brain for ZimaOS. Build from the repo root: docker build -f brain/Dockerfile -t scbl-brain .
# Run on the LAN only, with SCBL_BRIDGE_SECRET (and model keys) passed as env vars; never forward the port.
FROM python:3.12-slim
WORKDIR /app
COPY brain/ /app/
# Nothing outside a container can reach 127.0.0.1 inside it, so the image listens on all of its own addresses.
ENV BRAIN_HOST=0.0.0.0
EXPOSE 8765
CMD ["python", "brain.py"]
