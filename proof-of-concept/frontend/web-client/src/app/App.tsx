import { WorkbenchShell } from "../shell/components/WorkbenchShell";
import { useWorkbenchController } from "./useWorkbenchController";

export default function App() {
  const controller = useWorkbenchController();
  return <WorkbenchShell controller={controller} />;
}
