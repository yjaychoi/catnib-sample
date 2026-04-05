import type { ComponentPropsWithoutRef, ReactNode } from "react";
import { OverlayScrollbarsComponent } from "overlayscrollbars-react";

type ScrollAxis = "x" | "y" | "both";

export function ScrollContainer({
  axis = "y",
  children,
  className,
  ...rest
}: ComponentPropsWithoutRef<"div"> & {
  axis?: ScrollAxis;
  children: ReactNode;
}) {
  return (
    <OverlayScrollbarsComponent
      {...rest}
      className={className}
      defer
      options={{
        overflow: {
          x: axis === "x" || axis === "both" ? "scroll" : "hidden",
          y: axis === "y" || axis === "both" ? "scroll" : "hidden",
        },
        scrollbars: {
          autoHide: "leave",
          autoHideDelay: 200,
          clickScroll: true,
          dragScroll: true,
          theme: "os-theme-custom",
          visibility: "auto",
        },
      }}
    >
      {children}
    </OverlayScrollbarsComponent>
  );
}
