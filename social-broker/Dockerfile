FROM node:22-alpine

ENV NODE_ENV=production
WORKDIR /app

COPY package.json ./
RUN npm install --omit=dev --no-audit --no-fund

COPY src ./src
COPY migrations ./migrations
COPY server.mjs ./

USER node
EXPOSE 8080
CMD ["npm", "start"]
