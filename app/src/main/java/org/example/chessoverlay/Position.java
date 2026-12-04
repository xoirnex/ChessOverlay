package org.example.chessoverlay;
final class Position {
    static char[] start(){return ("rnbqkbnrpppppppp"+"................................"+"PPPPPPPPRNBQKBNR").toCharArray();}
    static int index(String m,int o){return (8-(m.charAt(o+1)-'0'))*8+m.charAt(o)-'a';}
    static char[] apply(char[] board,String m){
        char[] a=board.clone();int from=index(m,0),to=index(m,2);char p=a[from];a[from]='.';
        if(Character.toLowerCase(p)=='p' && a[to]=='.' && from%8!=to%8)a[(from/8)*8+to%8]='.';
        if(Character.toLowerCase(p)=='k' && Math.abs(from-to)==2){int rook=to>from?from+3:from-4,dst=to>from?from+1:from-1;a[dst]=a[rook];a[rook]='.';}
        if(m.length()==5)p=Character.isUpperCase(p)?Character.toUpperCase(m.charAt(4)):m.charAt(4);
        a[to]=p;return a;
    }
    static String fen(char[] b,boolean black){
        StringBuilder s=new StringBuilder();for(int y=0;y<8;y++){
            if(y>0)s.append('/');int empty=0;
            for(int x=0;x<8;x++){char p=b[y*8+x];if(p=='.')empty++;else{if(empty>0){s.append(empty);empty=0;}s.append(p);}}
            if(empty>0)s.append(empty);
        }
        // A single board image does not establish historical castling or en passant rights.
        return s.append(black?" b - - 0 1":" w - - 0 1").toString();
    }
    static char[] parsePlacement(String fen){
        String[] parts=fen.split(" ",-1);
        if(parts.length!=6)return null;
        String[] rows=parts[0].split("/",-1);
        if(rows.length!=8)return null;
        char[] result=new char[64];java.util.Arrays.fill(result,'.');
        for(int rank=0;rank<8;rank++){
            int file=0;
            for(char ch:rows[rank].toCharArray()){
                if(ch>='1'&&ch<='8')file+=ch-'0';
                else if(file<8 && "PNBRQKpnbrqk".indexOf(ch)>=0)result[rank*8+file++]=ch;
                else return null;
            }
            if(file!=8)return null;
        }
        return matchesFen(fen,result)?result:null;
    }
    static boolean matchesFen(String fen,char[] observed){
        String[] f=fen.split(" ",-1);
        if(f.length!=6||!f[1].matches("[wb]")||!f[0].equals(fen(observed,false).split(" ")[0]))return false;
        boolean black=f[1].equals("b");
        if(!validTurn(observed,black)||!(f[2].equals("-")||f[2].matches("(?=.)K?Q?k?q?")))return false;
        for(char right:f[2].toCharArray()){
            if(right=='-')continue;
            boolean white=Character.isUpperCase(right),shortSide=Character.toLowerCase(right)=='k';
            int rank=white?56:0;
            if(observed[rank+4]!=(white?'K':'k')||observed[rank+(shortSide?7:0)]!=(white?'R':'r'))return false;
        }
        if(!f[3].equals("-")){
            if(!f[3].matches(black?"[a-h]3":"[a-h]6"))return false;
            int ep=index(f[3],0),dir=black?-8:8;
            if(observed[ep]!='.'||observed[ep+dir]!=(black?'P':'p')||observed[ep-dir]!='.')return false;
        }
        return f[4].matches("[0-9]{1,3}")&&f[5].matches("[1-9][0-9]{0,4}");
    }
    static boolean plausible(char[] b){
        int w=0,k=0,wp=0,bp=0,wk=0,bk=0,wi=-1,bi=-1;
        for(int i=0;i<64;i++){char p=b[i];if(p=='.')continue;
            if(Character.isUpperCase(p))w++;else k++;
            if(p=='P')wp++;if(p=='p')bp++;if(p=='K'){wk++;wi=i;}if(p=='k'){bk++;bi=i;}
            if((p=='P'||p=='p')&&(i<8||i>=56))return false;
        }
        return w<=16&&k<=16&&wp<=8&&bp<=8&&wk==1&&bk==1&&Math.max(Math.abs(wi%8-bi%8),Math.abs(wi/8-bi/8))>1;
    }
    static boolean attacked(char[] b,int at,boolean byBlack){
        int tx=at%8,ty=at/8;
        for(int i=0;i<64;i++){char p=b[i];if(p=='.'||Character.isLowerCase(p)!=byBlack)continue;
            int x=i%8,y=i/8,dx=tx-x,dy=ty-y,ax=Math.abs(dx),ay=Math.abs(dy);
            if(dx==0&&dy==0)continue;
            char q=Character.toLowerCase(p);
            if(q=='p'&&ax==1&&dy==(byBlack?1:-1))return true;
            if(q=='n'&&ax*ay==2)return true;
            if(q=='k'&&Math.max(ax,ay)==1)return true;
            if((q=='b'&&ax==ay)||(q=='r'&&(dx==0||dy==0))||(q=='q'&&(dx==0||dy==0||ax==ay))){
                int sx=Integer.signum(dx),sy=Integer.signum(dy),a=x+sx,c=y+sy;boolean open=true;
                while(a!=tx||c!=ty){if(b[c*8+a]!='.'){open=false;break;}a+=sx;c+=sy;}
                if(open)return true;
            }
        }
        return false;
    }
    static boolean validTurn(char[] b,boolean black){
        if(!plausible(b))return false;
        char king=black?'K':'k';int i=new String(b).indexOf(king);
        return !attacked(b,i,black);
    }
}
