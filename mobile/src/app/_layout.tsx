import { useFonts } from "expo-font";
import { Stack } from "expo-router";
import * as SplashScreen from "expo-splash-screen";
import { StatusBar } from "expo-status-bar";
import { useEffect } from "react";

import { useTheme } from "@/hooks/use-theme";

SplashScreen.preventAutoHideAsync();

export default function RootLayout() {
  const theme = useTheme();
  const [loaded] = useFonts({
    "GeneralSans-Regular": require("@/assets/fonts/GeneralSans-Regular.ttf"),
    "GeneralSans-Medium": require("@/assets/fonts/GeneralSans-Medium.ttf"),
    "GeneralSans-Semibold": require("@/assets/fonts/GeneralSans-Semibold.ttf"),
  });

  useEffect(() => {
    if (loaded) void SplashScreen.hideAsync();
  }, [loaded]);

  if (!loaded) return null;

  return (
    <>
      <StatusBar style="auto" />
      <Stack
        screenOptions={{
          headerShown: false,
          contentStyle: { backgroundColor: theme.background },
        }}
      >
        <Stack.Screen name="index" />
        <Stack.Screen name="book/[id]" options={{ animation: "slide_from_right" }} />
      </Stack>
    </>
  );
}
