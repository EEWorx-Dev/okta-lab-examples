FROM node:24-alpine
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --omit=dev --no-audit --no-fund
COPY src ./src
COPY views ./views
COPY public ./public
COPY data/cif.json ./data/cif.json
RUN chmod -R a+rX /app/src /app/views /app/public /app/data
ENV NODE_ENV=production APP_PORT=8080 APP_BIND=0.0.0.0
EXPOSE 8080
USER node
CMD ["node", "src/server.js"]
