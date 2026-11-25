FROM node:24-alpine
WORKDIR /app
COPY package*.json ./
RUN npm install --omit=dev --no-audit --no-fund
COPY server.mjs ./
ENV PORT=8084 NODE_ENV=production
EXPOSE 8084
USER node
CMD ["node", "server.mjs"]
