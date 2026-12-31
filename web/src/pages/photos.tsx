import anvil from "../images/anvil.webp";
import hammer from "../images/hammer.webp";
import sparks from "../images/sparks.webp";
import { Footer, Logo, useTitle } from "../ui";

const photos = [
  { src: anvil, name: "Drill Bit Maker", by: "Michael Pereckas", at: "https://www.flickr.com/photos/beigephotos/2169097923" },
  { src: sparks, name: "SP 10-0055-006", by: "New Zealand Defence Force", at: "https://www.flickr.com/photos/nzdefenceforce/7458320096" },
  { src: hammer, name: "Le forgeron à la fête des remparts de Chatenois (67)", by: "Pernmith", at: "https://www.flickr.com/photos/pernmith/14313503248" },
];

export function Photos() {
  useTitle("Photos");
  return (
    <><header className="bar"><Logo /></header><main className="page"><h1>Photos</h1><p>All of them are shared under <a href="https://creativecommons.org/licenses/by/2.0/">CC BY 2.0</a>. They were cropped and made smaller, and some are darker here.</p>
      <ul className="photos">{photos.map(({ src, name, by, at }) => <li key={at}><img src={src} alt="" width={1024} height={682} /><p><a href={at}>{name}</a><br />{by}</p></li>)}</ul></main><Footer /></>
  );
}
