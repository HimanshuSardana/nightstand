import { useCallback, useEffect, useState } from "react";
import {
  ActivityIndicator,
  FlatList,
  Pressable,
  RefreshControl,
  StyleSheet,
  Text,
  View,
} from "react-native";
import { Image } from "expo-image";
import { useRouter } from "expo-router";
import { SafeAreaView } from "react-native-safe-area-context";

import { Fonts, Radius, Spacing } from "@/constants/theme";
import { useColorScheme } from "@/hooks/use-color-scheme";
import { useTheme } from "@/hooks/use-theme";
import { coverURL, listBooks, readingPercent, type Book } from "@/lib/api";

export default function ShelfScreen() {
  const theme = useTheme();
  const scheme = useColorScheme();
  const router = useRouter();
  const [books, setBooks] = useState<Book[] | null>(null);
  const [refreshing, setRefreshing] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setBooks(await listBooks());
      setFailure(null);
    } catch (error) {
      setFailure(error instanceof Error ? error.message : "the shelf could not be read");
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  async function refresh() {
    setRefreshing(true);
    await load();
    setRefreshing(false);
  }

  return (
    <SafeAreaView style={[styles.screen, { backgroundColor: theme.background }]} edges={["top"]}>
      <View style={styles.header}>
        <Image
          source={
            scheme === "dark"
              ? require("../../assets/images/logo-dark.png")
              : require("../../assets/images/logo-light.png")
          }
          style={styles.logo}
          accessibilityLabel="nightstand"
          contentFit="cover"
        />
        <Text style={[styles.count, { color: theme.muted, fontFamily: Fonts.regular }]}>
          {books === null
            ? "Reading the shelf…"
            : books.length === 0
              ? "Nothing on the shelf yet"
              : `${books.length} ${books.length === 1 ? "book" : "books"}`}
        </Text>
      </View>

      {books === null ? (
        <View style={styles.centered}>
          <ActivityIndicator color={theme.muted} />
        </View>
      ) : failure ? (
        <View style={styles.centered}>
          <Text style={[styles.emptyTitle, { color: theme.text, fontFamily: Fonts.medium }]}>
            The shelf could not be read
          </Text>
          <Text style={[styles.emptyBody, { color: theme.muted, fontFamily: Fonts.regular }]}>
            {failure}
          </Text>
          <Pressable onPress={() => void load()} style={[styles.button, { borderColor: theme.line }]}>
            <Text style={{ color: theme.text, fontFamily: Fonts.medium }}>Try again</Text>
          </Pressable>
        </View>
      ) : books.length === 0 ? (
        <View style={styles.centered}>
          <Text style={[styles.emptyTitle, { color: theme.text, fontFamily: Fonts.medium }]}>
            Nothing on the shelf yet
          </Text>
          <Text style={[styles.emptyBody, { color: theme.muted, fontFamily: Fonts.regular }]}>
            Add a book from the web app and it appears here, with the page you left it on.
          </Text>
        </View>
      ) : (
        <FlatList
          data={books}
          keyExtractor={(book) => book.id}
          numColumns={2}
          columnWrapperStyle={styles.row}
          contentContainerStyle={styles.grid}
          refreshControl={
            <RefreshControl refreshing={refreshing} onRefresh={refresh} tintColor={theme.muted} />
          }
          renderItem={({ item }) => (
            <BookCard book={item} onPress={() => router.push(`/book/${item.id}`)} />
          )}
        />
      )}
    </SafeAreaView>
  );
}

function BookCard({ book, onPress }: { book: Book; onPress: () => void }) {
  const theme = useTheme();
  const percent = readingPercent(book);
  const cover = coverURL(book);

  return (
    <Pressable onPress={onPress} style={styles.card} accessibilityRole="button">
      <View
        style={[
          styles.coverFrame,
          { backgroundColor: theme.surface, borderColor: theme.line },
        ]}
      >
        {cover ? (
          <Image source={{ uri: cover }} style={styles.cover} contentFit="cover" transition={150} />
        ) : (
          <Text style={[styles.coverFallback, { color: theme.muted, fontFamily: Fonts.regular }]}>
            {book.title}
          </Text>
        )}
      </View>

      <Text
        numberOfLines={1}
        style={[styles.title, { color: theme.text, fontFamily: Fonts.medium }]}
      >
        {book.title}
      </Text>
      <Text
        numberOfLines={1}
        style={[styles.author, { color: theme.muted, fontFamily: Fonts.regular }]}
      >
        {book.author || "Unknown author"}
      </Text>

      <View style={styles.progressRow}>
        <View style={[styles.track, { backgroundColor: theme.line }]}>
          <View
            style={[styles.fill, { width: `${percent}%`, backgroundColor: theme.progress }]}
          />
        </View>
        <Text style={[styles.percent, { color: theme.muted, fontFamily: Fonts.regular }]}>
          {percent > 0 ? `${percent}%` : "—"}
        </Text>
      </View>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1 },
  header: { paddingHorizontal: Spacing.xl, paddingTop: Spacing.lg, paddingBottom: Spacing.md },
  logo: { width: 32, height: 32, borderRadius: 8 },
  count: { fontSize: 13, marginTop: 2 },
  centered: { flex: 1, alignItems: "center", justifyContent: "center", padding: Spacing.xl },
  emptyTitle: { fontSize: 17, marginBottom: 6 },
  emptyBody: { fontSize: 14, textAlign: "center", lineHeight: 20, maxWidth: 300 },
  button: { marginTop: Spacing.lg, borderWidth: 1, borderRadius: Radius.md, paddingHorizontal: 16, paddingVertical: 8 },
  grid: { paddingHorizontal: Spacing.xl, paddingBottom: Spacing.xxl },
  row: { gap: Spacing.lg },
  card: { flex: 1, marginBottom: Spacing.xl },
  coverFrame: {
    aspectRatio: 2 / 3,
    borderRadius: Radius.md,
    borderWidth: 1,
    overflow: "hidden",
    alignItems: "center",
    justifyContent: "center",
  },
  cover: { width: "100%", height: "100%" },
  coverFallback: { padding: 12, fontSize: 13, textAlign: "center" },
  title: { fontSize: 15, marginTop: Spacing.sm },
  author: { fontSize: 13, marginTop: 1 },
  progressRow: { flexDirection: "row", alignItems: "center", gap: Spacing.sm, marginTop: 6 },
  track: { flex: 1, height: 3, borderRadius: 2, overflow: "hidden" },
  fill: { height: "100%", borderRadius: 2 },
  percent: { fontSize: 11, minWidth: 26, textAlign: "right" },
});
