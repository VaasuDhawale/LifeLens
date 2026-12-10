import { MobileShell } from "./components/MobileShell.tsx";
import { Home } from "./pages/Home.tsx";
import { isAndroidNative } from "./services/platform.ts";

export default function App() {
  return isAndroidNative() ? <MobileShell /> : <Home />;
}
