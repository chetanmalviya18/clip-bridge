export function App() {
  return (
    <main className="min-h-screen flex items-center justify-center p-6">
      <div className="max-w-lg w-full rounded-2xl border border-slate-800 bg-slate-900/70 p-8 shadow-xl">
        <span className="inline-block rounded-full bg-sky-500/10 px-3 py-1 text-xs font-medium text-sky-400">
          Setup Ready
        </span>
        <h1 className="mt-4 text-2xl font-semibold tracking-tight text-white">
          ClipBridge Web PWA
        </h1>
        <p className="mt-2 text-sm text-slate-400">
          React 19, TypeScript, Tailwind CSS, and Web Share Target manifest scaffolded.
        </p>
      </div>
    </main>
  )
}

export default App
