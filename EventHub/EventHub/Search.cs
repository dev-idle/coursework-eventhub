namespace EventHub
{
    // The search of the admin app: a word in the text starts with what was typed, in any case.
    public static class Search
    {
        public static bool StartsWord(string text, string search)
        {
            // A space goes first and line breaks become spaces, so every word follows a space
            string words = " " + text.Replace('\n', ' ');
            return words.Contains(" " + search, StringComparison.OrdinalIgnoreCase);
        }
    }
}
