import { useEffect } from 'react'
import { createBrowserRouter, RouterProvider } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { AppShell } from '@/app/shell/AppShell'
import { StreamPage } from '@/pages/StreamPage/StreamPage'
import { LibraryPage } from '@/pages/LibraryPage/LibraryPage'
import { SettingsPage } from '@/pages/SettingsPage/SettingsPage'
import { usePrefs } from '@/lib/prefsStore'
import { ErrorState } from '@/ui/States'
import { Button } from '@/ui/Button'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      // 个人单机应用：数据变化只来自扫描和自己播放，10 秒的陈旧期足够
      staleTime: 10_000,
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
})

const router = createBrowserRouter([
  {
    path: '/',
    element: <AppShell />,
    errorElement: (
      <div className="grid min-h-svh place-items-center">
        <ErrorState
          title="页面出错了"
          description="刷新一下试试。如果反复出现，检查浏览器控制台的报错。"
          action={
            <Button variant="secondary" onClick={() => window.location.reload()}>
              刷新页面
            </Button>
          }
        />
      </div>
    ),
    children: [
      { index: true, element: <StreamPage /> },
      { path: 'library', element: <LibraryPage /> },
      { path: 'settings', element: <SettingsPage /> },
    ],
  },
])

export function App() {
  /* 设置是全局的：启动时加载一次，播放页 / 仓库页 / 设置页共用同一份 */
  const loadPrefs = usePrefs((s) => s.load)
  useEffect(() => {
    void loadPrefs()
  }, [loadPrefs])

  return (
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  )
}
