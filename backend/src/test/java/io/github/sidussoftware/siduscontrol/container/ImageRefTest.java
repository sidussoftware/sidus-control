package io.github.sidussoftware.siduscontrol.container;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ImageRefTest {

  @ParameterizedTest
  @CsvSource({
    "postgres:17,17",
    "ghcr.io/a/b:v1.2,v1.2",
    "reg:5000/app,",
    "reg:5000/app:2,2",
    "nginx,",
    "nginx@sha256:0123456789abcdef,sha256:01234567",
    "nginx:1@sha256:0123456789abcdef,1",
    "reg:5000/app@sha256:0123456789abcdef,sha256:01234567",
    "sha256:0123456789abcdef,sha256:01234567", // Docker names an image without a tag this way
    "nginx@sha256:012,sha256:012",
    "nginx@sha256:,",
    "nginx@broken,",
    "nginx:,",
    "'',",
  })
  void readsTheVersion(String image, String expected) {
    assertThat(ImageRef.version(image)).isEqualTo(expected);
  }
}
