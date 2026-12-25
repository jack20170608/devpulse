import Image from "next/image";

export function BrandMark({ size = 28 }: { size?: number }) {
  return (
    <Image
      src="/devpulse-logo.svg"
      alt=""
      width={size}
      height={size}
      priority
      className="flex-none rounded-[8px]"
    />
  );
}
