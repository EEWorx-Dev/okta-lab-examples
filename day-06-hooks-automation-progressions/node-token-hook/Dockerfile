FROM node:22-alpine
WORKDIR /app
COPY package.json server.js tiers.csv ./
ENV NODE_ENV=production PORT=8082
USER node
EXPOSE 8082
HEALTHCHECK --interval=30s --timeout=3s CMD wget -qO- http://127.0.0.1:8082/healthz || exit 1
CMD ["node", "server.js"]
