import { useCallback, useEffect, useState } from "react";
import { Link } from "react-router";
import { call, type NewsPost } from "../api.ts";
import { Icon, type IconName } from "../components/Icons.tsx";
import { InView } from "../components/InView.tsx";
import { useT } from "../i18n.ts";

type HealthState = "operational" | "degraded" | "outage";

type ServiceEntry = {
  id: string;
  state: HealthState;
  latencyMs: number | null;
  uptimeMs?: number | null;
  detail?: string | null;
};

type NodeEntry = {
  name: string;
  state: HealthState;
  latencyMs: number | null;
  uptimeMs: number | null;
  httpStatus: number;
};

type StatusPayload = {
  overall: HealthState;
  checkedAt: number;
  demo?: boolean;
  services: ServiceEntry[];
  nodes: NodeEntry[];
};

const serviceMeta: Record<string, { icon: IconName; title: { de: string; en: string }; desc: { de: string; en: string } }> = {
  gateway: {
    icon: "rocket",
    title: { de: "API & Gateway", en: "API & Gateway" },
    desc: { de: "Konten, Chats, Spaces, Rollen und Echtzeit-Events", en: "Accounts, chats, spaces, roles and real-time events" },
  },
  voice: {
    icon: "voice",
    title: { de: "Voice & 4K-Streaming", en: "Voice & 4K Streaming" },
    desc: { de: "Sprachkanäle, Anrufe und E2E-verschlüsseltes Media-Relay", en: "Voice channels, calls and E2E-encrypted media relay" },
  },
  watch: {
    icon: "sparkles",
    title: { de: "WatchTogether & Sync", en: "WatchTogether & Sync" },
    desc: { de: "Taktgeber, Räume, Queue und Wiedergabe-Synchronisation", en: "Clock sync, rooms, queue and playback coordination" },
  },
  updates: {
    icon: "download",
    title: { de: "Updates & Releases", en: "Updates & Releases" },
    desc: { de: "Desktop- und Android-Updates mit SHA-256-Prüfung", en: "Desktop and Android updates with SHA-256 verification" },
  },
  webapp: {
    icon: "globe",
    title: { de: "Web-App (phreox.talk)", en: "Web App (phreox.talk)" },
    desc: { de: "Phreox direkt im Browser ohne Installation", en: "Phreox directly in the browser without installation" },
  },
  website: {
    icon: "spaces",
    title: { de: "Website (phreox.com)", en: "Website (phreox.com)" },
    desc: { de: "Info-Seiten, News, Support und Release-Downloads", en: "Product pages, news, support and release downloads" },
  },
};

function badge(state: HealthState, de: boolean) {
  if (state === "operational") return { label: de ? "Betriebsbereit" : "Operational", dot: "#57f287", text: "text-emerald-500", bg: "bg-emerald-500/12 border-emerald-500/25" };
  if (state === "degraded") return { label: de ? "Eingeschränkt" : "Degraded", dot: "#f0b232", text: "text-amber-500", bg: "bg-amber-500/12 border-amber-500/25" };

  return { label: de ? "Störung" : "Outage", dot: "#ed4245", text: "text-rose-500", bg: "bg-rose-500/12 border-rose-500/25" };
}

function formatUptime(ms: number | null | undefined, de: boolean): string | null {
  if (!ms || ms <= 0) return null;
  const totalMinutes = Math.floor(ms / 60_000);
  const days = Math.floor(totalMinutes / 1440);
  const hours = Math.floor((totalMinutes % 1440) / 60);
  const minutes = totalMinutes % 60;

  if (days > 0) return de ? `${days} T ${hours} Std` : `${days}d ${hours}h`;
  if (hours > 0) return de ? `${hours} Std ${minutes} Min` : `${hours}h ${minutes}m`;

  return de ? `${minutes} Min` : `${minutes}m`;
}

function formatClock(timestamp: number, lang: "de" | "en"): string {
  return new Date(timestamp).toLocaleTimeString(lang === "de" ? "de-DE" : "en-US", { hour: "2-digit", minute: "2-digit", second: "2-digit" });
}

export function Status() {
  const { lang } = useT();
  const de = lang === "de";

  const [data, setData] = useState<StatusPayload | null>(null);
  const [notices, setNotices] = useState<NewsPost[]>([]);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState(false);

  const load = useCallback(async (fresh = false) => {
    if (fresh) setRefreshing(true);

    try {
      const result = await call<StatusPayload>("GET", fresh ? "/status?fresh=1" : "/status");

      setData(result);
      setError(false);
    } catch {
      setError(true);
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, []);

  useEffect(() => {
    void load(false);
    call<NewsPost[]>("GET", "/news")
      .then((list) => setNotices(list.filter((item) => item.category === "maintenance" || item.category === "announcement").slice(0, 5)))
      .catch(() => setNotices([]));

    const timer = setInterval(() => void load(false), 30_000);

    return () => clearInterval(timer);
  }, [load]);

  const overall: HealthState = error ? "outage" : (data?.overall ?? "operational");
  const heroBg = overall === "operational" ? "var(--violet)" : overall === "degraded" ? "#b45309" : "#b91c1c";
  const heroTitle = loading
    ? (de ? "Systemstatus wird geprüft …" : "Checking system status …")
    : error
      ? (de ? "Status-Abfrage fehlgeschlagen" : "Status check unavailable")
      : overall === "operational"
        ? (de ? "Alle Systeme betriebsbereit" : "All systems operational")
        : overall === "degraded"
          ? (de ? "Teilweise eingeschränkt" : "Partial service degradation")
          : (de ? "Aktuelle Störung erkannt" : "Service disruption detected");

  const heroSubtitle = loading
    ? (de ? "Live-Prüfung aller Cluster-Knoten, Relays und Dienste." : "Probing cluster nodes, relays and services live.")
    : error
      ? (de ? "Der Status-Endpunkt hat gerade nicht geantwortet. Bitte erneut prüfen." : "The status endpoint did not respond. Please retry in a moment.")
      : overall === "operational"
        ? (de ? "API, Voice, 4K-Streaming, WatchTogether und Updates antworten normal." : "API, voice, 4K streaming, WatchTogether and updates are responding normally.")
        : (de ? "Mindestens ein Dienst meldet erhöhte Latenz oder ist aktuell nicht erreichbar." : "At least one service is reporting degraded performance or is unreachable.");

  const healthyNodes = data?.nodes.filter((node) => node.state === "operational").length ?? 0;
  const totalNodes = data?.nodes.length ?? 0;

  const services: ServiceEntry[] = data?.services ?? Object.keys(serviceMeta).map((id) => ({ id, state: "operational", latencyMs: null, uptimeMs: null, detail: null }));

  return (
    <main className="pb-10">
      <section className="relative overflow-hidden text-white transition-colors duration-500" style={{ background: heroBg }}>
        <div className="pointer-events-none absolute -top-24 -right-24 size-[34rem] rounded-full border border-white/15" aria-hidden="true" />
        <div className="pointer-events-none absolute -top-10 -right-10 size-[22rem] rounded-full border border-white/10" aria-hidden="true" />
        <div className="relative z-10 mx-auto max-w-[84rem] px-5 pt-20 pb-24">
          <div className="flex flex-wrap items-center justify-between gap-4">
            <span className="inline-flex items-center gap-2.5 rounded-full bg-white/15 px-4 py-1.5 text-sm font-semibold backdrop-blur">
              <span className="relative flex size-2.5">
                {overall === "operational" && !loading && <span className="absolute inline-flex size-full animate-ping rounded-full bg-[#57f287] opacity-75" />}
                <span className="relative inline-flex size-2.5 rounded-full" style={{ background: loading ? "#fff" : badge(overall, de).dot }} />
              </span>
              {de ? "Live-Systemstatus" : "Live System Status"}
              {data?.demo && <span className="rounded bg-white/20 px-1.5 py-0.5 text-[11px] uppercase tracking-wider">Demo</span>}
            </span>

            <button
              type="button"
              onClick={() => void load(true)}
              disabled={refreshing}
              className="inline-flex cursor-pointer items-center gap-2 rounded-full bg-white/15 px-4 py-2 text-sm font-semibold text-white backdrop-blur transition hover:bg-white/25 active:scale-95 disabled:opacity-60"
            >
              <span className={refreshing ? "inline-block animate-spin" : "inline-block"}>↻</span>
              {refreshing ? (de ? "Prüft …" : "Checking …") : (de ? "Jetzt prüfen" : "Refresh")}
            </button>
          </div>

          <h1 className="display mt-5 max-w-[16ch] text-[clamp(2.8rem,7vw,5.4rem)]">{heroTitle}</h1>
          <p className="mt-4 max-w-2xl text-lg text-white/85 sm:text-xl">{heroSubtitle}</p>

          <div className="mt-6 flex flex-wrap items-center gap-x-6 gap-y-2 text-sm text-white/80">
            {data && (
              <span>
                {de ? "Zuletzt geprüft:" : "Last checked:"}{" "}
                <strong className="font-mono text-white">{formatClock(data.checkedAt, lang)}</strong>
              </span>
            )}
            {totalNodes > 0 && (
              <span>
                {de ? "Cluster-Knoten:" : "Cluster nodes:"}{" "}
                <strong className="font-mono text-white">{healthyNodes}/{totalNodes}</strong>
              </span>
            )}
            <span>{de ? "Automatische Aktualisierung alle 30 Sek." : "Auto-refreshes every 30s"}</span>
          </div>
        </div>
      </section>

      <section className="relative z-20 mx-auto -mt-10 max-w-[84rem] px-5">
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {services.map((entry) => {
            const meta = serviceMeta[entry.id] ?? { icon: "rocket" as IconName, title: { de: entry.id, en: entry.id }, desc: { de: "", en: "" } };
            const state = badge(entry.state, de);
            const uptime = formatUptime(entry.uptimeMs, de);

            return (
              <div key={entry.id} className="lift flex flex-col justify-between gap-4 rounded-2xl border border-black/10 bg-(--paper) p-6 shadow-sm">
                <div className="flex items-start justify-between gap-3">
                  <div className="flex items-center gap-3">
                    <span className="flex size-11 shrink-0 items-center justify-center rounded-xl bg-(--violet)/12 text-(--violet-deep)">
                      <Icon name={meta.icon} className="size-5" />
                    </span>
                    <div>
                      <h2 className="font-bold leading-tight">{meta.title[lang]}</h2>
                      <p className="mt-0.5 text-sm text-(--text-washed)">{meta.desc[lang]}</p>
                    </div>
                  </div>
                </div>

                <div className="flex flex-wrap items-center justify-between gap-2 border-t border-black/10 pt-3.5 text-xs">
                  <span className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 font-semibold ${state.bg} ${state.text}`}>
                    <span className="size-2 rounded-full" style={{ background: state.dot }} />
                    {loading ? (de ? "Prüft …" : "Checking …") : state.label}
                  </span>

                  <div className="flex items-center gap-3 font-mono text-(--text-dark)">
                    {entry.latencyMs !== null && <span>{entry.latencyMs} ms</span>}
                    {uptime && <span>{de ? "Laufzeit" : "Uptime"} {uptime}</span>}
                    {entry.detail && <span>v{entry.detail.replace(/^v/, "")}</span>}
                  </div>
                </div>
              </div>
            );
          })}
        </div>
      </section>

      {data && data.nodes.length > 0 && (
        <section className="mx-auto mt-16 max-w-[84rem] px-5">
          <InView>
            <h2 className="display text-[clamp(2rem,4.5vw,3.4rem)]">{de ? "Cluster-Knoten" : "Cluster Nodes"}</h2>
            <p className="mt-2 text-(--text-washed)">
              {de ? "Direkte Health-Checks gegen alle aktiven Phreox-Service-Knoten." : "Direct health probes against all active Phreox service nodes."}
            </p>
          </InView>

          <div className="mt-6 overflow-hidden rounded-2xl border border-black/10 bg-(--paper) divide-y divide-black/10">
            {data.nodes.map((node) => {
              const state = badge(node.state, de);
              const uptime = formatUptime(node.uptimeMs, de);
              const barPct = node.latencyMs === null ? 0 : Math.min(100, Math.max(8, Math.round((node.latencyMs / 250) * 100)));

              return (
                <div key={node.name} className="flex flex-wrap items-center justify-between gap-4 px-6 py-4">
                  <div className="flex items-center gap-3">
                    <span className="size-2.5 rounded-full" style={{ background: state.dot }} />
                    <div>
                      <p className="font-mono text-sm font-semibold">{node.name}</p>
                      <p className="text-xs text-(--text-dark)">
                        {state.label}
                        {node.httpStatus > 0 ? ` · HTTP ${node.httpStatus}` : ""}
                        {uptime ? ` · ${de ? "Laufzeit" : "Uptime"} ${uptime}` : ""}
                      </p>
                    </div>
                  </div>

                  <div className="flex items-center gap-3">
                    <div className="hidden h-2 w-28 overflow-hidden rounded-full bg-black/10 sm:block">
                      <div className="h-full rounded-full transition-all duration-300" style={{ width: `${barPct}%`, background: state.dot }} />
                    </div>
                    <span className="w-16 text-right font-mono text-sm font-semibold">
                      {node.latencyMs !== null ? `${node.latencyMs} ms` : "—"}
                    </span>
                  </div>
                </div>
              );
            })}
          </div>
        </section>
      )}

      <section className="mx-auto mt-16 max-w-[84rem] px-5">
        <InView>
          <div className="flex flex-wrap items-end justify-between gap-4">
            <div>
              <h2 className="display text-[clamp(2rem,4.5vw,3.4rem)]">{de ? "Wartung & Meldungen" : "Maintenance & Notices"}</h2>
              <p className="mt-2 text-(--text-washed)">
                {de ? "Aktuelle Wartungsfenster und offizielle Status-Ankündigungen." : "Scheduled maintenance windows and official status announcements."}
              </p>
            </div>
            <Link to="/news" className="text-sm font-semibold text-(--violet-deep) hover:underline">
              {de ? "Alle News ansehen →" : "View all news →"}
            </Link>
          </div>
        </InView>

        {notices.length === 0 ? (
          <div className="mt-6 flex items-center gap-4 rounded-2xl border border-black/10 bg-(--paper) p-6">
            <span className="flex size-10 shrink-0 items-center justify-center rounded-xl bg-emerald-500/15 text-emerald-500">
              <Icon name="check" className="size-5" />
            </span>
            <div>
              <p className="font-bold">{de ? "Keine laufenden Störungen oder Wartungen" : "No active incidents or scheduled maintenance"}</p>
              <p className="text-sm text-(--text-washed)">
                {de ? "Sobald ein Wartungsfenster geplant ist, erscheint es automatisch hier und in den News." : "Whenever maintenance is scheduled, it appears automatically here and in News."}
              </p>
            </div>
          </div>
        ) : (
          <div className="mt-6 grid gap-3">
            {notices.map((item) => (
              <Link
                key={item.id}
                to={`/news/${item.id}`}
                className="lift flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-black/10 bg-(--paper) p-5"
              >
                <div>
                  <span className="inline-block rounded-full bg-(--violet)/12 px-2.5 py-0.5 text-xs font-semibold text-(--violet-deep)">
                    {item.category === "maintenance" ? (de ? "Wartung" : "Maintenance") : (de ? "Ankündigung" : "Announcement")}
                  </span>
                  <h3 className="mt-1.5 font-bold">{item.title}</h3>
                </div>
                <span className="font-mono text-xs text-(--text-dark)">
                  {new Date(item.createdAt).toLocaleDateString(lang === "de" ? "de-DE" : "en-US", { dateStyle: "medium" })}
                </span>
              </Link>
            ))}
          </div>
        )}
      </section>

      <section className="mx-auto mt-16 max-w-[84rem] px-5">
        <div className="flex flex-wrap items-center justify-between gap-4 rounded-2xl border border-black/10 bg-(--paper) p-6 sm:px-8">
          <div>
            <p className="font-bold text-lg">{de ? "Trotzdem ein Problem?" : "Still running into an issue?"}</p>
            <p className="text-sm text-(--text-washed)">
              {de ? "Nutze den Mikrofon-Test, die FAQs oder sende uns eine Diagnose im Support." : "Try the microphone check, browse FAQs or send us a diagnostic snippet in Support."}
            </p>
          </div>
          <div className="flex flex-wrap gap-3">
            <Link to="/support" className="btn btn-primary">{de ? "Zum Support" : "Open Support"}</Link>
            <Link to="/download" className="btn btn-ghost">{de ? "Downloads" : "Downloads"}</Link>
          </div>
        </div>
      </section>
    </main>
  );
}
