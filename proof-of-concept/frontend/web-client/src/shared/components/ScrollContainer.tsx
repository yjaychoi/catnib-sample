import {
  forwardRef,
  useImperativeHandle,
  useRef,
  type ComponentPropsWithoutRef,
  type ReactNode,
} from "react";
import { OverlayScrollbarsComponent } from "overlayscrollbars-react";
import type { OverlayScrollbars } from "overlayscrollbars";
import type { OverlayScrollbarsComponentRef } from "overlayscrollbars-react";

type ScrollAxis = "x" | "y" | "both";

export interface ScrollContainerHandle {
  getElement: () => HTMLDivElement | null;
  getScrollElement: () => HTMLElement | null;
  getScrollbars: () => OverlayScrollbars | null;
  update: () => void;
}

export const ScrollContainer = forwardRef<
  ScrollContainerHandle,
  ComponentPropsWithoutRef<"div"> & {
    axis?: ScrollAxis;
    children: ReactNode;
  }
>(function ScrollContainer({ axis = "y", children, className, ...rest }, ref) {
  const osRef = useRef<OverlayScrollbarsComponentRef<"div"> | null>(null);

  useImperativeHandle(
    ref,
    () => ({
      getElement: () => osRef.current?.getElement() ?? null,
      getScrollElement: () => osRef.current?.osInstance()?.elements().viewport ?? null,
      getScrollbars: () => osRef.current?.osInstance() ?? null,
      update: () => {
        osRef.current?.osInstance()?.update(true);
      },
    }),
    []
  );

  return (
    <OverlayScrollbarsComponent
      {...rest}
      ref={osRef}
      className={className}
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
});
