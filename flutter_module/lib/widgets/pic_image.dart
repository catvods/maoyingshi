import 'package:material_ui/material_ui.dart';

import 'poster_loader.dart';

/// Shared card image. All loading goes through [PosterLoader]
/// (disk + memory cache, bounded priority concurrency,
/// cancellation on recycle, display-size decode, fast retry +
/// fallback URL, tap-to-retry on failure) — see poster_loader.dart
/// for why bare Image.network made home posters crawl.
///
/// Loading shows the titled placeholder (never a blank colour
/// block); failure keeps the placeholder and adds a retry hint.
class PicImage extends StatelessWidget {
  const PicImage({
    super.key,
    required this.picUrl,
    required this.picReferer,
    required this.picCookie,
    required this.picUserAgent,
    required this.picExtraHeadersJson,
    required this.fallbackPicUrl,
    required this.placeholderText,
    required this.placeholderColor,
    required this.height,
  });

  final String picUrl;
  final String picReferer;
  final String picCookie;
  final String picUserAgent;
  final String picExtraHeadersJson;
  final String fallbackPicUrl;
  final String placeholderText;
  final int placeholderColor;
  final double height;

  Widget _placeholder() {
    // 占位字清晰：字号随卡高缩放（小行不溢出、大卡不发虚），
    // 粗体+阴影压住饱和底色，浅色占位底上也读得清。
    final double fontSize = (height * 0.36).clamp(14.0, 44.0);
    return Container(
      width: double.infinity,
      height: height,
      color: Color(placeholderColor),
      alignment: Alignment.center,
      padding: const EdgeInsets.symmetric(horizontal: 6),
      child: Text(
        placeholderText,
        style: TextStyle(
          color: Colors.white,
          fontSize: fontSize,
          fontWeight: FontWeight.w700,
          height: 1.1,
          shadows: const <Shadow>[
            Shadow(
              color: Color(0x66000000),
              blurRadius: 4,
              offset: Offset(0, 1),
            ),
          ],
        ),
        textAlign: TextAlign.center,
        maxLines: 2,
        overflow: TextOverflow.ellipsis,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Container(
      color: Color(placeholderColor),
      child: PosterImage(
        url: picUrl,
        fallbackUrl: fallbackPicUrl,
        headers: posterHeaders(
          referer: picReferer,
          cookie: picCookie,
          userAgent: picUserAgent,
          extraHeadersJson: picExtraHeadersJson,
        ),
        placeholder: _placeholder(),
        height: height,
        // Cards are small: cap the decode well below hero size.
        maxDecodeWidth: height > 170 ? 1080 : 720,
      ),
    );
  }
}
