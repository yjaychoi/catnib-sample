import logoUrl from "../assets/generated/app-logo.png";

export function Logo({ className = "" }: { className?: string }) {
  return <img alt="catnib" className={className} draggable={false} src={logoUrl} />;
}
