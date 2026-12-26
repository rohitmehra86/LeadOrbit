import type { NextConfig } from "next";

const publicApi = process.env.NEXT_PUBLIC_API_BASE_URL || "";
const apiProxyTarget = (
  process.env.API_PROXY_TARGET ||
  (publicApi.startsWith("http") ? publicApi : "") ||
  "http://127.0.0.1:43127"
).replace(/\/$/, "");

const nextConfig: NextConfig = {
  reactStrictMode: true,
  // Dev only: Next 16 blocks dev scripts/HMR for hosts other than localhost, which left
  // http://127.0.0.1:34127 (our FRONTEND_URL / Meta OAuth return) stuck on "Checking session…".
  // To test on a phone over Wi-Fi, add this PC's LAN IP here (e.g. "192.168.1.20").
  allowedDevOrigins: ["127.0.0.1"],
  // Standalone output for the combined Render image (Next + Spring).
  output: "standalone",
  experimental: {
    // The API is reached through the rewrites below. Defaults would cut it short:
    // - 30 s proxy timeout: publishing a video waits up to 4 min for Meta to process it.
    // - 10 MB proxied body: photos may be up to 15 MB (videos upload straight to Storage).
    proxyTimeout: 330_000,
    proxyClientMaxBodySize: "16mb",
  },
  async headers() {
    return [
      {
        source: "/:path*",
        headers: [
          { key: "X-Content-Type-Options", value: "nosniff" },
          { key: "X-Frame-Options", value: "DENY" },
          { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
          {
            key: "Permissions-Policy",
            value: "camera=(), microphone=(), geolocation=(), payment=()",
          },
        ],
      },
      {
        source: "/app/:path*",
        headers: [{ key: "Cache-Control", value: "no-store, no-cache, must-revalidate" }],
      },
      {
        source: "/(login|signup|register|mfa|reset-password|accept-invite)",
        headers: [{ key: "Cache-Control", value: "no-store, no-cache, must-revalidate" }],
      },
    ];
  },
  async rewrites() {
    return [
      {
        source: "/api-proxy/:path*",
        destination: `${apiProxyTarget}/:path*`,
      },
      // Keep Render health + direct API paths working on the public port.
      {
        source: "/livez",
        destination: `${apiProxyTarget}/livez`,
      },
      {
        source: "/readyz",
        destination: `${apiProxyTarget}/readyz`,
      },
      {
        source: "/api/v1/:path*",
        destination: `${apiProxyTarget}/api/v1/:path*`,
      },
      {
        source: "/actuator/:path*",
        destination: `${apiProxyTarget}/actuator/:path*`,
      },
      // /privacy, /privacy-policy, /terms, /terms-of-service are Next.js routes
      // (Meta App Dashboard + product legal URLs).
    ];
  },
};

export default nextConfig;
