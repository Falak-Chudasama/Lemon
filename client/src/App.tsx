import React from 'react'

export default function App() {
  return (
    <div className="min-h-screen bg-[#FFFFFF] dark:bg-[#121211] text-[#171715] dark:text-[#F4F3EF] flex items-center justify-center p-6">
      <div className="w-full max-w-md rounded-[20px] bg-[#FFFFFF] dark:bg-[#1C1C1A] border border-black/[0.06] dark:border-white/[0.06] p-8 shadow-sm">
        <div className="flex items-center gap-3 mb-6">
          <img
            src="/lemon-icon.png"
            alt="Lemon"
            className="w-9 h-9 rounded-[10px]"
          />
          <div>
            <h1 className="font-mono text-[20px] font-semibold tracking-tight leading-none">
              Lemon
            </h1>
            <p className="text-[12px] text-[#6D6A63] dark:text-[#8C8980] mt-1 font-mono">
              WEB CLIENT RETIRED
            </p>
          </div>
        </div>

        <p className="text-[14px] leading-relaxed text-[#55534D] dark:text-[#B3B0A8] mb-5">
          The Lemon web dashboard is intentionally paused. Lemon runs strictly
          on your Android phone, while this host server operates in passive
          sync-only mode over Tailscale to back up your rules, snaps, and DNS
          profiles in MongoDB.
        </p>

        <div className="rounded-[12px] bg-[#F7F7F7] dark:bg-[#181816] border border-black/[0.05] dark:border-white/[0.06] p-4 space-y-2 font-mono text-[12px]">
          <div className="flex items-center justify-between">
            <span className="text-[#6D6A63] dark:text-[#8C8980]">MODE</span>
            <span className="text-[#B45309] dark:text-[#FBDB7B] font-semibold">SYNC_ONLY</span>
          </div>
          <div className="flex items-center justify-between">
            <span className="text-[#6D6A63] dark:text-[#8C8980]">DESKTOP DNS</span>
            <span className="text-[#55534D] dark:text-[#B3B0A8]">DISABLED</span>
          </div>
          <div className="flex items-center justify-between">
            <span className="text-[#6D6A63] dark:text-[#8C8980]">SYNC ENDPOINT</span>
            <span className="text-[#171715] dark:text-[#F4F3EF]">/api/sync</span>
          </div>
          <div className="flex items-center justify-between">
            <span className="text-[#6D6A63] dark:text-[#8C8980]">STORAGE</span>
            <span className="text-[#171715] dark:text-[#F4F3EF]">mongodb/lemon</span>
          </div>
        </div>
      </div>
    </div>
  )
}
