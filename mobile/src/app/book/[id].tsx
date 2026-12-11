import { useCallback, useEffect, useState, type JSX } from "react";
import {
  ActivityIndicator,
  Linking,
  Platform,
  Pressable,
  StyleSheet,
  Text,
  View,
} from "react-native";
import { useLocalSearchParams, useRouter } from "expo-router";
import { SafeAreaView } from "react-native-safe-area-context";
import { WebView } from "react-native-webview";

import { Fonts, Radius, Spacing } from "@/constants/theme";
import { useTheme } from "@/hooks/use-theme";
import { getBook, readingPercent, READER_URL, type Book } from "@/lib/api";

// The reader is the web app's page: pdf.js and epub.js need a browser engine,
// so a phone shows that page in a web view rather than reimplementing it.
export default function BookScreen(): JSX.Element {
  const theme = useTheme();
  const router = useRouter();
  const { id } = useLocalSearchParams<{ id: string }>();
  const [book, setBook] = useState<Book | null>(null);
  const [failure, setFailure] = useState<string | null>(null);

  const load = useCallback(async () => {
    if (!id) return;
    try {
      setBook(await getBook(id));
      setFailure(null);
    } catch (error) {
      setFailure(error instanceof Error ? error.message : "the book could not be read");
    }
  }, [id]);

  useEffect(() => {
    void load();
  }, [load]);

  const readerURL = book ? `${READER_URL}/book/${book.id}` : null;

  return (
    <SafeAreaView style={[styles.screen, { backgroundColor: theme.background }]} edges={["top"]}>
      <View style={[styles.header, { borderBottomColor: theme.line }]}>
        <Pressable onPress={() => router.back()} hitSlop={12} accessibilityLabel="Back to the shelf">
          <Text style={[styles.back, { color: theme.muted }]}>‹</Text>
        </Pressable>
        <View style={styles.headerText}>
          <Text numberOfLines={1} style={[styles.title, { color: theme.text, fontFamily: Fonts.medium }]}>
            {book?.title ?? "Loading…"}
          </Text>
          <Text numberOfLines={1} style={[styles.author, { color: theme.muted, fontFamily: Fonts.regular }]}>
            {book ? `${book.author || "Unknown author"} · ${readingPercent(book)}%` : ""}
          </Text>
        </View>
        {readerURL && Platform.OS !== "web" ? (
          <Pressable
            onPress={() => void Linking.openURL(readerURL)}
            hitSlop={12}
            accessibilityLabel="Open in the browser"
          >
            <Text style={[styles.back, { color: theme.muted, fontSize: 15 }]}>↗</Text>
          </Pressable>
        ) : null}
      </View>

      {failure ? (
        <View style={styles.centered}>
          <Text style={[styles.title, { color: theme.text, fontFamily: Fonts.medium }]}>
            This book could not be opened
          </Text>
          <Text style={[styles.author, { color: theme.muted, fontFamily: Fonts.regular }]}>
            {failure}
          </Text>
          <Pressable onPress={() => void load()} style={[styles.button, { borderColor: theme.line }]}>
            <Text style={{ color: theme.text, fontFamily: Fonts.medium }}>Try again</Text>
          </Pressable>
        </View>
      ) : !readerURL || Platform.OS === "web" ? (
        <View style={styles.centered}>
          <Text style={[styles.title, { color: theme.text, fontFamily: Fonts.medium }]}>
            {book ? book.title : "Loading…"}
          </Text>
          <Text style={[styles.author, { color: theme.muted, fontFamily: Fonts.regular, textAlign: "center" }]}>
            The reader runs in a browser. Tap below to open it.
          </Text>
          {readerURL ? (
            <Pressable
              onPress={() => void Linking.openURL(readerURL)}
              style={[styles.button, { borderColor: theme.line }]}
            >
              <Text style={{ color: theme.text, fontFamily: Fonts.medium }}>Open the reader</Text>
            </Pressable>
          ) : (
            <ActivityIndicator color={theme.muted} style={{ marginTop: Spacing.lg }} />
          )}
        </View>
      ) : (
        <WebView
          source={{ uri: readerURL }}
          style={{ flex: 1, backgroundColor: theme.background }}
          originWhitelist={["*"]}
          allowsLinkPreview={false}
          onLoadEnd={() => {
            void load();
          }}
        />
      )}
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1 },
  header: {
    flexDirection: "row",
    alignItems: "center",
    gap: Spacing.md,
    paddingHorizontal: Spacing.lg,
    paddingBottom: Spacing.sm,
    borderBottomWidth: 1,
  },
  headerText: { flex: 1 },
  back: { fontSize: 26, lineHeight: 30 },
  title: { fontSize: 15 },
  author: { fontSize: 12, marginTop: 1 },
  centered: { flex: 1, alignItems: "center", justifyContent: "center", padding: Spacing.xl, gap: 6 },
  button: {
    marginTop: Spacing.lg,
    borderWidth: 1,
    borderRadius: Radius.md,
    paddingHorizontal: 16,
    paddingVertical: 8,
  },
});
