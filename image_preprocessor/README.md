# Document preprocessor

Needs Java 21 and Maven, plus LibreOffice for DOC/XLS/PPT/ODF/RTF/TXT/CSV.

    mvn spring-boot:run
    curl -F file=@bill.pdf "http://localhost:8080/api/preprocess" -OJ

Query options: mode=color|gray|bw, crop=false (margin cropping is on by default).
Shadow, noise and faint text are corrected automatically.
One page returns page.png; several return pages.zip. All pages are kept, including blank ones.
There is no authentication: do not expose it publicly as is.
