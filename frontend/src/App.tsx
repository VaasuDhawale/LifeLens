import { DesktopGate } from "./components/WindowsPanel.tsx";
import { MotionConfig } from "framer-motion";
import { MobileShell } from "./components/MobileShell.tsx";
import { Launch } from "./components/Workspace.tsx";
import { Home } from "./pages/Home.tsx";
import { isAndroidNative } from "./services/platform.ts";
import "./pages/v22.css";
import "./pages/workspace.css";
import "./pages/overview.css";
import "./pages/mobile.css";

export default function App() {
  return (
    <MotionConfig reducedMotion="user">
      <Launch>{isAndroidNative() ? <MobileShell /> : <DesktopGate><Home /></DesktopGate>}</Launch>
    </MotionConfig>
  );
}
