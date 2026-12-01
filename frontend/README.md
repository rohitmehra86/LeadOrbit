# LeadOrbit Frontend

Next.js 16 App Router + TypeScript + Tailwind.

```bash
cp .env.example .env.local
npm install
npm run dev   # http://127.0.0.1:34127
```

Set `NEXT_PUBLIC_API_BASE_URL` to the Spring Boot base URL (local default `http://127.0.0.1:43127`).

Production on Render: root directory `frontend`, build `npm install && npm run build`, start `npm start`.
